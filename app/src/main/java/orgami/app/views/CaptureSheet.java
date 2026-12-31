package orgami.app.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.InsertedLines;
import orgami.app.controls.PlaceChooser;
import orgami.app.controls.SpokenArea;
import orgami.app.controls.SpokenField;
import orgami.app.controls.TemplateList;
import orgami.app.i18n.Messages;
import orgami.app.model.CapturePlace;
import orgami.app.model.CapturePlaces;
import orgami.app.model.DateWords;
import orgami.app.model.TitleRuns;
import orgami.app.model.TypeAhead;
import orgami.app.model.TypedDates;
import orgami.app.model.TypedTitle;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.write.CaptureForm;
import orgami.app.write.CaptureForm.Missing;
import orgami.app.write.CaptureForm.Reading;
import orgami.app.write.CaptureForm.Where;
import orgami.app.write.DatePicker;
import orgami.app.write.SelectedEntry;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CaptureTemplates;
import orgami.engine.operations.CaptureTemplates.Asked;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Asks for a new entry: its title and text, what the template leaves open, and shows the lines that
 * it would add. It holds what the user types and decides nothing: every change is told to the
 * {@link Owner}, which says what became of it.
 */
public final class CaptureSheet extends VBox {
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
  private static final int MOST_PLACES = 50;

  /** What the sheet hands on. */
  public interface Owner {
    /** The form has changed. */
    void changed();

    /** The user wants the entry. */
    void capture();

    /** The user wants the entry although something advises against it. */
    void captureAnyway();

    /** The user leaves; what is typed is kept. */
    void leave();

    /** The user drops what is typed. */
    void restart();
  }

  /**
   * What the sheet is filled from.
   *
   * @param selected the entry that is selected, if there is one alone
   * @param here whether the new entry goes under it, whatever the template says
   * @param recent where the last entries went, the latest first
   * @param suggested where the entry goes unless the user says otherwise
   */
  public record Context(
      SessionState state,
      Optional<SelectedEntry> selected,
      boolean here,
      CapturePlaces places,
      List<CapturePlace> recent,
      Optional<CapturePlace> suggested) {}

  private final Messages messages;
  private final Owner owner;
  private final TemplateList templates;
  private final VBox templateBox;
  private final TextField title = new SpokenField();
  private final Label read = text("capture-read");
  private final PlaceChooser chooser;
  private final Label fixedPlace = text("field-value");
  private final HBox place;
  private final ChoiceButton order;
  private final HBox orderRow;
  private final DateField scheduled;
  private final DateField deadline;
  private final TextArea body = new SpokenArea();
  private final InsertedLines lines;
  private final VBox preview;
  private final Label problem = text("field-problem");
  private final Button capture;
  private final Button anyway;
  private final Button restart;
  private final ScrollPane scroll;
  private final VBox form;

  private Context context;
  private Template template;
  private Optional<Where> where = Optional.empty();
  private CaptureEntry.Position position;

  /** The text that the template gave: it goes with it as long as the user has not touched it. */
  private String givenBody = "";

  /**
   * Whether the entry has a scheduled date from elsewhere: the field is there whatever the
   * template.
   */
  private boolean dated;

  /** While the sheet changes its own fields, nobody is told. */
  private boolean filling;

  /**
   * @param picker what dates can be picked with, besides typing them
   */
  public CaptureSheet(
      Messages messages, Context context, Optional<DatePicker> picker, Owner owner) {
    this.messages = messages;
    this.context = context;
    this.owner = owner;
    CapturePreferences preferences = context.state().preferences().capture();
    this.position =
        switch (preferences.askedPosition()) {
          case FIRST_CHILD, ASK -> CaptureEntry.Position.FIRST;
          case LAST_CHILD -> CaptureEntry.Position.LAST;
          case BY_DATE_DESC -> CaptureEntry.Position.BY_DATE_DESC;
        };
    this.template =
        preferences
            .defaultTemplate()
            .flatMap(name ->
                preferences.templates().stream().filter(one -> one.name().equals(name)).findFirst())
            .orElseGet(() -> CaptureForm.blank(preferences));
    this.givenBody = template.body();
    getStyleClass().addAll("sheet", "capture-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    setMinHeight(0);

    templates =
        new TemplateList(
            messages.text("capture.template"),
            messages.text("capture.template.none"),
            this::use,
            title::requestFocus);
    templateBox = new VBox(name("capture.template"), templates);
    templateBox.getStyleClass().add("capture-field");

    title.setAccessibleText(messages.text("capture.field.title"));
    title.getStyleClass().add("capture-title");
    // Enter in the title is enough for most entries.
    title.setOnAction(_ -> owner.capture());
    VBox titleBox = new VBox(name("capture.field.title"), title, read);
    titleBox.getStyleClass().add("capture-field");

    chooser = new PlaceChooser(messages, messages.text("capture.where"), this::rows);
    place = row("capture.where", new VBox(chooser, fixedPlace));
    order = new ChoiceButton(messages.text("capture.position"));
    orderRow = row("capture.position", order);
    scheduled = new DateField(PlanningKeyword.SCHEDULED, "capture.scheduled", picker);
    deadline = new DateField(PlanningKeyword.DEADLINE, "capture.deadline", picker);

    body.setText(givenBody);
    body.setAccessibleText(messages.text("capture.body"));
    body.setPrefRowCount(3);
    body.setMinHeight(USE_PREF_SIZE);
    body.setWrapText(true);
    body.setAccessibleHelp(messages.text("text.leave"));
    VBox bodyBox = new VBox(name("capture.body"), body, text("text-leave"));
    ((Label) bodyBox.getChildren().getLast()).setText(messages.text("text.leave"));
    bodyBox.getStyleClass().add("capture-field");
    lines = new InsertedLines(messages);
    preview = new VBox(name("capture.preview"), lines);
    preview.getStyleClass().add("capture-field");

    form =
        new VBox(
            templateBox, titleBox, place, orderRow, scheduled.row, deadline.row, bodyBox, preview);
    form.getStyleClass().add("capture-form");
    scroll =
        new ScrollPane(form) {
          @Override
          public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
          }
        };
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.setMinHeight(0);
    VBox.setVgrow(scroll, Priority.ALWAYS);

    Label heading = text("sheet-title");
    heading.setText(messages.text("capture.title"));
    capture = new Button(messages.text("capture.do"));
    capture.getStyleClass().add("primary-button");
    capture.setOnAction(_ -> owner.capture());
    anyway = new Button(messages.text("write.anyway"));
    anyway.setOnAction(_ -> owner.captureAnyway());
    Button leave = new Button(messages.text("capture.leave"));
    leave.setOnAction(_ -> owner.leave());
    restart = new Button(messages.text("capture.restart"));
    restart.setOnAction(_ -> owner.restart());
    FlowPane actions = new FlowPane(capture, anyway, leave, restart);
    actions.getStyleClass().add("sheet-actions");
    actions.setMinHeight(USE_PREF_SIZE);
    problem.setMinHeight(USE_PREF_SIZE);
    getChildren().addAll(heading, scroll, problem, actions);

    title.textProperty().addListener((_, _, _) -> changed());
    body.textProperty().addListener((_, _, _) -> changed());
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    sceneProperty()
        .flatMap(scene -> scene.focusOwnerProperty())
        .addListener((ObservableValue<? extends Node> _, Node _, Node _) -> revealLater());
    // The lines to add take more room, or less, while the user types.
    form.heightProperty().addListener((_, _, _) -> revealLater());
    scroll.viewportBoundsProperty().addListener((_, _, _) -> revealLater());
    visible(anyway, false);
    explain(Optional.empty());
    fill();
  }

  // --- What the owner reads and says -----------------------------------------

  /** Takes other files, preferences or another selection; what is typed stays. */
  public void show(Context now) {
    context = now;
    fill();
  }

  /** Takes the date at which the user wants the entry; it can be changed like one that is typed. */
  public void schedule(PlannedDate date) {
    dated = true;
    fill();
    scheduled.take(Optional.of(date));
  }

  /** Returns what the user has said so far; nothing as long as a date of a field is none. */
  public Optional<CaptureForm> form(Optional<String> identifier) {
    if (scheduled.isWrong() || deadline.isWrong()) {
      return Optional.empty();
    }
    return Optional.of(
        new CaptureForm(
            effective(),
            title.getText(),
            body.getText(),
            answered(),
            context.selected(),
            position,
            scheduled.date(),
            deadline.date(),
            identifier));
  }

  /** Says how the title line is read. */
  public void explainTitle(Reading reading) {
    TypedTitle typed = reading.typed();
    title.pseudoClassStateChanged(INVALID, typed.problem().isPresent());
    read.pseudoClassStateChanged(INVALID, typed.problem().isPresent());
    read.setText(
        typed
            .problem()
            .map(this::words)
            .orElseGet(() -> {
              String parts = words(typed);
              return parts.isEmpty()
                  ? messages.text(
                      "capture.title.hint",
                      reading.keywords().active().stream().findFirst().orElse("TODO"))
                  : parts;
            }));
    title.setAccessibleHelp(read.getText());
  }

  /** Shows the lines that would be added. */
  public void showLines(LineDiff diff) {
    lines.show(diff);
  }

  /** Says why there are no lines to show. */
  public void showNoLines(String text) {
    lines.explain(text);
  }

  /** Shows why the entry cannot be written, or nothing. */
  public void explain(Optional<String> refusal) {
    problem.setText(refusal.orElse(""));
    visible(problem, refusal.isPresent());
    capture.setAccessibleHelp(refusal.orElse(null));
  }

  /** Offers to write against an advice. */
  public void offerAnyway(boolean offered) {
    visible(anyway, offered);
  }

  /** Whether the entry is on its way, so that nothing can be changed. */
  public void setWaiting(boolean waits) {
    form.setDisable(waits);
    capture.setDisable(waits);
    anyway.setDisable(waits);
    restart.setDisable(waits);
  }

  /** Puts the keyboard where something is missing. */
  public void goTo(Missing missing) {
    switch (missing) {
      case TITLE, DATE -> title.requestFocus();
      case DESTINATION, SELECTION, PATH -> {
        if (place.isVisible() && chooser.isVisible()) {
          chooser.button().requestFocus();
        } else if (templateBox.isVisible()) {
          templates.requestFocus();
        }
      }
    }
  }

  /** Puts the keyboard in the date that is none. */
  public void goToWrongDate() {
    (scheduled.isWrong() ? scheduled : deadline).field.requestFocus();
  }

  /** Whether the user has typed something that would be missed. */
  public boolean isTouched() {
    return !title.getText().isBlank() || !body.getText().equals(givenBody);
  }

  /** Returns the place that the user has chosen, if the entry goes to it. */
  public Optional<CapturePlace> chosenPlace() {
    return asks(Asked.DESTINATION) && answered().orElse(null) instanceof Where.In(CapturePlace in)
        ? Optional.of(in)
        : Optional.empty();
  }

  @Override
  public void requestFocus() {
    if (scroll.getSkin() == null) {
      // The form is in the scene, and can have the focus, once its scroll pane has a skin.
      applyCss();
    }
    if (templateBox.isVisible() && title.getText().isEmpty()) {
      templates.requestFocus();
    } else {
      title.requestFocus();
      title.end();
    }
  }

  // --- What tests look at ----------------------------------------------------

  public TextField title() {
    return title;
  }

  public TextArea body() {
    return body;
  }

  public TemplateList templates() {
    return templates;
  }

  public PlaceChooser chooser() {
    return chooser;
  }

  public ChoiceButton order() {
    return order;
  }

  /** The field of the scheduled date, or of the deadline. */
  public TextField date(PlanningKeyword which) {
    return which == PlanningKeyword.SCHEDULED ? scheduled.field : deadline.field;
  }

  public InsertedLines lines() {
    return lines;
  }

  /** What is said of the title line. */
  public String reading() {
    return read.getText();
  }

  /** The reason why nothing can be written; empty if there is none. */
  public String problem() {
    return problem.getText();
  }

  // --- The form --------------------------------------------------------------

  private void use(Template chosen) {
    if (filling || chosen.equals(template)) {
      return;
    }
    boolean own = !body.getText().equals(givenBody);
    template = chosen;
    givenBody = chosen.body();
    filling = true;
    if (!own) {
      body.setText(givenBody);
    }
    if (!dated) {
      scheduled.restart();
    }
    deadline.restart();
    filling = false;
    fill();
    owner.changed();
  }

  /** The template with what does not depend on it: the selected entry and the date. */
  private Template effective() {
    Template placed = context.here() ? CaptureForm.underSelected(template) : template;
    return dated ? CaptureForm.askingWhen(placed) : placed;
  }

  private boolean asks(Asked what) {
    return CaptureTemplates.asked(context.state().preferences(), effective()).contains(what);
  }

  /** What the user has chosen, else what is suggested. */
  private Optional<Where> answered() {
    return where
        .filter(chosen -> !(chosen instanceof Where.Selected) || context.selected().isPresent())
        .or(() -> context.suggested().map(Where.In::new));
  }

  private void fill() {
    filling = true;
    CapturePreferences preferences = context.state().preferences().capture();
    List<Template> declared = preferences.templates();
    Template blank = CaptureForm.blank(preferences);
    List<Template> all = Stream.concat(Stream.of(blank), declared.stream()).toList();
    visible(preview, preferences.showPreview());
    if (!all.contains(template)) {
      template =
          declared.stream()
              .filter(other -> other.name().equals(template.name()))
              .findFirst()
              .orElse(blank);
    }
    templates.show(all, template);
    visible(templateBox, !declared.isEmpty());

    boolean asked = asks(Asked.DESTINATION);
    visible(chooser, asked);
    visible(fixedPlace, !asked);
    if (asked) {
      chooser.show(
          answered().map(this::name).orElseGet(() -> messages.text("capture.where.choose")));
      chooser.refresh();
    } else {
      fixedPlace.setText(fixedPlace());
    }
    visible(orderRow, asks(Asked.POSITION));
    Map<CaptureEntry.Position, String> orders = new LinkedHashMap<>();
    orders.put(CaptureEntry.Position.FIRST, messages.text("capture.position.first"));
    orders.put(CaptureEntry.Position.LAST, messages.text("capture.position.last"));
    orders.put(CaptureEntry.Position.BY_DATE_DESC, messages.text("capture.position.by-date"));
    order.show(
        orders.get(position),
        orders.entrySet().stream()
            .map(choice ->
                new ChoiceButton.Choice(
                    choice.getValue(),
                    choice.getKey() == position,
                    () -> {
                      position = choice.getKey();
                      fill();
                      owner.changed();
                    }))
            .toList());
    visible(scheduled.row, asks(Asked.SCHEDULED));
    visible(deadline.row, asks(Asked.DEADLINE));
    scheduled.read();
    deadline.read();
    filling = false;
  }

  /** Says where the template puts the entry. */
  private String fixedPlace() {
    return switch (effective().target()) {
      case CapturePreferences.Target.InFile(String path, List<String> outline) ->
          name(path, outline);
      case CapturePreferences.Target.InDateTree(String path, List<String> outline) ->
          messages.text("capture.where.date-tree", name(path, outline));
      case CapturePreferences.Target.UnderSelected _ -> name(new Where.Selected());
      case CapturePreferences.Target.Asked _ -> "";
    };
  }

  private String name(String path, List<String> outline) {
    Optional<Path> file = CaptureForm.file(context.state().content(), path);
    return file.map(found -> context.places().name(new CapturePlace(found, outline))).orElse(path);
  }

  private String name(Where chosen) {
    return switch (chosen) {
      case Where.Selected _ ->
          context
              .selected()
              .map(entry -> messages.text("capture.where.under", plainTitle(entry)))
              .orElseGet(() -> messages.text("capture.missing.selection"));
      case Where.In(CapturePlace in) -> context.places().name(in);
    };
  }

  private String plainTitle(SelectedEntry entry) {
    String plain = TitleRuns.plain(TitleRuns.of(entry.info()));
    return plain.isBlank() ? messages.text("capture.where.untitled") : plain;
  }

  private List<PlaceChooser.Row> rows(String typed) {
    List<PlaceChooser.Row> rows = new ArrayList<>();
    CapturePlaces places = context.places();
    if (context.selected().isPresent()) {
      String under = name(new Where.Selected());
      if (TypeAhead.folded(under).contains(TypeAhead.folded(typed.strip()))) {
        rows.add(choice(under, messages.text("capture.where.selected"), new Where.Selected()));
      }
    }
    Set<CapturePlace> recent = new HashSet<>();
    context.recent().stream()
        .filter(places::has)
        .filter(known -> places.matches(known, typed))
        .forEach(known -> {
          recent.add(known);
          rows.add(
              choice(
                  places.name(known), messages.text("capture.where.recent"), new Where.In(known)));
        });
    places
        .matching(typed, recent, MOST_PLACES)
        .forEach(known -> rows.add(choice(places.name(known), "", new Where.In(known))));
    places
        .newFile(typed)
        .ifPresent(known ->
            rows.add(
                choice(
                    places.name(known),
                    messages.text("capture.where.new-file"),
                    new Where.In(known))));
    return rows;
  }

  private PlaceChooser.Row choice(String name, String note, Where chosen) {
    return new PlaceChooser.Row(
        name,
        note,
        () -> {
          where = Optional.of(chosen);
          fill();
          owner.changed();
        });
  }

  // --- Words -----------------------------------------------------------------

  private String words(TypedTitle typed) {
    List<String> parts = new ArrayList<>();
    typed.keyword().ifPresent(word -> parts.add(messages.text("capture.read.state", word)));
    typed.priority().ifPresent(word -> parts.add(messages.text("capture.read.priority", word)));
    if (!typed.tags().isEmpty()) {
      parts.add(messages.text("capture.read.tags", String.join(", ", typed.tags())));
    }
    typed
        .scheduled()
        .ifPresent(date -> parts.add(messages.text("capture.read.scheduled", words(date))));
    typed
        .deadline()
        .ifPresent(date -> parts.add(messages.text("capture.read.deadline", words(date))));
    return parts.stream().collect(Collectors.joining(" · "));
  }

  private String words(TypedTitle.Problem wrong) {
    return messages.text(
        switch (wrong.kind()) {
          case NO_DATE -> "capture.date.none-after";
          case NOT_A_DATE -> "capture.date.unknown";
          case TWICE -> "capture.date.twice";
        },
        wrong.text());
  }

  private String words(PlannedDate date) {
    DateWords words = new DateWords(messages, context.state().today());
    String day =
        date.when()
            .date()
            .toLocalDate()
            .map(words::title)
            .orElseGet(() -> messages.text("capture.date.not-in-calendar"));
    String text =
        date.when()
            .start()
            .map(start ->
                messages.text("capture.date.at", day, words.time(start, date.when().end())))
            .orElse(day);
    return date.repeater().isPresent() || date.delay().isPresent()
        ? messages.text("capture.date.with-rule", text)
        : text;
  }

  // --- Keyboard and layout ---------------------------------------------------

  private void changed() {
    if (!filling) {
      owner.changed();
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ENTER && event.isShortcutDown()) {
      event.consume();
      if (!capture.isDisabled()) {
        owner.capture();
      }
    } else if (event.getCode() == KeyCode.ESCAPE && !chooser.isOpen()) {
      event.consume();
      if (!capture.isDisabled()) {
        owner.leave();
      }
    }
  }

  /** Once everything has its new place. */
  private void revealLater() {
    Platform.runLater(() -> {
      if (getScene() != null) {
        reveal(getScene().getFocusOwner());
      }
    });
  }

  /** What has the keyboard is in sight. */
  private void reveal(Node now) {
    if (now == null || !isInForm(now)) {
      return;
    }
    Bounds area = form.sceneToLocal(now.localToScene(now.getLayoutBounds()));
    double hidden = form.getHeight() - scroll.getViewportBounds().getHeight();
    if (hidden <= 0) {
      return;
    }
    double top = scroll.getVvalue() * hidden;
    double bottom = top + scroll.getViewportBounds().getHeight();
    if (area.getMinY() < top) {
      scroll.setVvalue(area.getMinY() / hidden);
    } else if (area.getMaxY() > bottom) {
      scroll.setVvalue(
          Math.min(1, (area.getMaxY() - scroll.getViewportBounds().getHeight()) / hidden));
    }
  }

  private boolean isInForm(Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (at == form) {
        return true;
      }
    }
    return false;
  }

  private Label name(String key) {
    Label label = new Label(messages.text(key));
    label.getStyleClass().add("field-name");
    return label;
  }

  private static Label text(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  private HBox row(String key, Node editor) {
    HBox row = new HBox(name(key), editor);
    row.getStyleClass().add("capture-row");
    HBox.setHgrow(editor, Priority.ALWAYS);
    return row;
  }

  private static void visible(Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }

  /** A date that the template asks for: typed, or picked if there is something to pick it with. */
  private final class DateField {
    private final TextField field = new SpokenField();
    private final Label meaning = text("capture-read");
    private final HBox row;

    /** What was picked, as long as the text says it. */
    private Optional<PlannedDate> picked = Optional.empty();

    private Optional<PlannedDate> typed = Optional.empty();

    private final PlanningKeyword which;

    DateField(PlanningKeyword which, String key, Optional<DatePicker> picker) {
      this.which = which;
      field.setAccessibleText(messages.text(key));
      HBox.setHgrow(field, Priority.ALWAYS);
      HBox editor = new HBox(field);
      editor.getStyleClass().add("capture-date");
      if (picker.isPresent()) {
        Button pick = new Button();
        pick.setGraphic(
            (which == PlanningKeyword.SCHEDULED ? Icon.SCHEDULED : Icon.DEADLINE).node());
        pick.getStyleClass().add("icon-button");
        // Else it is that of a text, which it has not, and is not the same each time.
        pick.setMinHeight(Button.USE_PREF_SIZE);
        pick.setAccessibleText(messages.text("capture.date.pick", messages.text(key)));
        pick.setOnAction(_ -> picker.get().pick(which, counting(), pick, this::take));
        editor.getChildren().add(pick);
      }
      row = row(key, new VBox(editor, meaning));
      restart();
      field.setOnAction(_ -> owner.capture());
      field
          .textProperty()
          .addListener((_, _, _) -> {
            if (!filling) {
              picked = Optional.empty();
              read();
              owner.changed();
            }
          });
    }

    /** Org proposes today. */
    private void restart() {
      picked = Optional.empty();
      field.setText(messages.text("capture.date.proposed"));
    }

    /** The date that the entry would get: one in the title line comes before that of the field. */
    private Optional<PlannedDate> counting() {
      TypedDates dates = new TypedDates(messages, context.state().today());
      return TypedTitle.date(title.getText(), which, dates).or(this::date);
    }

    /**
     * Takes what was picked, or no date at all. A date of the title line would come before it, and
     * goes.
     */
    private void take(Optional<PlannedDate> date) {
      filling = true;
      String line = TypedTitle.without(title.getText(), which);
      if (!line.equals(title.getText())) {
        title.setText(line);
      }
      field.setText(date.map(DateField::typed).orElse(""));
      filling = false;
      picked = date;
      read();
      owner.changed();
    }

    private static String typed(PlannedDate date) {
      String day =
          String.format(
              Locale.ROOT,
              "%04d-%02d-%02d",
              date.when().date().year(),
              date.when().date().month(),
              date.when().date().day());
      return day
          + date.when().start().map(start -> " " + typed(start)).orElse("")
          + date.when().end().map(end -> "-" + typed(end)).orElse("");
    }

    private static String typed(ClockTime time) {
      return String.format(Locale.ROOT, "%02d:%02d", time.hour(), time.minute());
    }

    private void read() {
      typed = new TypedDates(messages, context.state().today()).parse(field.getText());
      field.pseudoClassStateChanged(INVALID, isWrong());
      meaning.pseudoClassStateChanged(INVALID, isWrong());
      meaning.setText(
          isWrong()
              ? messages.text("capture.date.unknown", field.getText().strip())
              : date()
                  .map(CaptureSheet.this::words)
                  .orElseGet(() -> messages.text("capture.date.no-date")));
      field.setAccessibleHelp(meaning.getText());
    }

    private Optional<PlannedDate> date() {
      return picked.or(() -> typed);
    }

    /** Whether there is a text that is no date; what is not shown is not wrong. */
    private boolean isWrong() {
      return row.isVisible() && date().isEmpty() && !field.getText().isBlank();
    }
  }
}
