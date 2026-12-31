package orgami.app.views;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.value.ObservableBooleanValue;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.controls.DraftField;
import orgami.app.controls.MessagePane;
import orgami.app.controls.PropertyEditor;
import orgami.app.controls.SpokenArea;
import orgami.app.controls.SpokenField;
import orgami.app.controls.TagPill;
import orgami.app.controls.WordFlow;
import orgami.app.i18n.Messages;
import orgami.app.model.DateMark;
import orgami.app.model.EntryMatches;
import orgami.app.model.InspectorModel;
import orgami.app.model.InspectorModel.PriorityChoice;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.TagMark;
import orgami.app.model.PropertyInput;
import orgami.app.model.SeveralModel;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.theme.Tint;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.DateEditor;
import orgami.app.write.EachEntry.Command;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.SetTags;
import orgami.engine.preferences.InspectorPreferences;
import orgami.engine.preferences.InspectorPreferences.Section;
import orgami.engine.settings.Settings;
import orgami.engine.settings.TagSettings;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The form of the selected entries (plan/UI.md §3). It shows what the state of the session says of
 * them, and nothing else: a change is submitted, one operation for each, and its field waits until
 * the state that comes after it. Used on the JavaFX Application Thread.
 */
public final class InspectorPane extends StackPane {
  private static final Log LOG = Log.of(InspectorPane.class);
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");
  private static final PseudoClass INHERITED = PseudoClass.getPseudoClass("inherited");

  /** What separates the tags that are typed at once, as at the prompt of Org. */
  private static final Pattern BETWEEN_TAGS = Pattern.compile("[\\s:,]+");

  /** Makes a change that the inspector asks for. */
  @FunctionalInterface
  public interface Submitter {
    /**
     * @param done runs once the state of the session has it, or once it is refused
     */
    void submit(Change change, Consumer<Outcome> done);
  }

  /** What can be opened from elsewhere. */
  public enum Field {
    STATE(Section.STATE),
    PRIORITY(Section.PRIORITY),
    TAGS(Section.TAGS),
    PROPERTY(Section.PROPERTIES);

    private final Section section;

    Field(Section section) {
      this.section = section;
    }

    Section section() {
      return section;
    }
  }

  /** Changes several entries with one command. */
  @FunctionalInterface
  public interface Changer {
    /**
     * @param over runs once the state of the session has what was done, or if nothing was
     */
    void change(List<SelectedEntry> entries, Command command, Runnable over);
  }

  /** What was read for a selection. */
  private sealed interface Loaded {}

  private record Nothing() implements Loaded {}

  /**
   * @param same whether it is the entry that is shown already
   */
  private record One(InspectorModel model, boolean same) implements Loaded {}

  /**
   * @param same whether they are the entries that are shown already
   */
  private record Several(SeveralModel model, boolean same) implements Loaded {}

  private final Messages messages;
  private final Submitter submitter;
  private final Changer changer;
  private final DateEditor dates;
  private final Background.Slot slot;
  private final Form form;

  private List<SelectedEntry> selected = List.of();
  private SessionState session;

  /** The entry of the form; empty if the form is not shown. */
  private Optional<InspectorModel> model = Optional.empty();

  /** The form of several entries; empty if it is not shown. */
  private Optional<SeveralForm> several = Optional.empty();

  /** What is to be opened once the selection is shown. */
  private Optional<Field> opening = Optional.empty();

  /** Whether a change of the entry shown is on its way, or the state after it. */
  private boolean busy;

  /**
   * Whether the entry shown may be that of an earlier state. What is asked for then waits: made of
   * the entry as it was, it would undo what has changed, or do nothing.
   */
  private boolean reading;

  /** Whether what is being read was asked for after the change: then a later one is as well. */
  private boolean settling;

  /** Counts the entries shown, to know the answers that concern a former one. */
  private int shown;

  private Consumer<SelectedEntry> onOpenSource = _ -> {};

  /** What stands over all that the inspector has to show; see {@link #cover}. */
  private Optional<Node> cover = Optional.empty();

  private Runnable onUncovered = () -> {};

  /** What the inspector has to show of what is selected. */
  private List<Node> content = List.of();

  /** What links to the file that is shown while no entry is selected. */
  private Optional<Node> fileLinks = Optional.empty();

  private final ScrollPane linksPage = new ScrollPane();

  /** What waits for the state after the change that is on its way. */
  private final Deque<Consumer<SelectedEntry>> waiting = new ArrayDeque<>();

  public InspectorPane(
      Background background,
      Messages messages,
      Submitter submitter,
      Changer changer,
      DateEditor dates) {
    this.messages = messages;
    this.submitter = submitter;
    this.changer = changer;
    this.dates = dates;
    this.slot = background.slot();
    this.form = new Form();
    getStyleClass().add("inspector");
    showNothing();
  }

  /**
   * Shows the entries that are selected, as they are in a state of the session.
   *
   * @param entries as displayed, possibly from an earlier state
   */
  public void show(List<SelectedEntry> entries, SessionState state) {
    if (!isSelected(entries)) {
      opening = Optional.empty();
    }
    selected = List.copyOf(entries);
    session = state;
    reading = true;
    load(false);
  }

  /** Sets what opens the text of the entry in the editor, from its source. */
  public void setOnOpenSource(Consumer<SelectedEntry> action) {
    onOpenSource = action;
  }

  /**
   * Sets what the button under the log does, which shows what git knows of the entry; without it
   * there is no button.
   */
  public void setOnShowHistory(Runnable action, ObservableBooleanValue disabled) {
    form.history.setOnAction(_ -> action.run());
    form.history.disableProperty().bind(disabled);
    form.history.setVisible(true);
    form.history.setManaged(true);
  }

  /**
   * Shows something in the place of the form, which goes on following what is selected out of
   * sight. A field that is opened from elsewhere takes the place back.
   *
   * @param onUncovered runs once it is gone, whoever took it away
   */
  public void cover(Node node, Runnable onUncovered) {
    form.commit();
    cover = Optional.of(node);
    this.onUncovered = onUncovered;
    fill(List.copyOf(content));
  }

  /** Takes away what {@link #cover} shows, if it does. */
  public void uncover() {
    if (cover.isPresent()) {
      cover = Optional.empty();
      fill(List.copyOf(content));
      onUncovered.run();
    }
  }

  private void fill(List<? extends Node> nodes) {
    content = List.copyOf(nodes);
    getChildren().setAll(cover.<List<Node>>map(List::of).orElse(content));
  }

  /** The entry of the form, as it was read last. */
  public Optional<InspectorModel> model() {
    return model;
  }

  /** Returns the field of a planned date, if the form is in sight and has the dates. */
  public Optional<Node> dateField(PlanningKeyword which) {
    if (!isInSight() || cover.isPresent()) {
      return Optional.empty();
    }
    return model.isEmpty()
        ? several.flatMap(shown -> shown.dateField(which))
        : form.sections.isShown(Section.DATES)
            ? Optional.of(which == PlanningKeyword.DEADLINE ? form.deadline : form.scheduled)
            : Optional.empty();
  }

  /** Whether the pane is shown, whatever it has to show. */
  public boolean isInSight() {
    boolean inSight = getScene() != null;
    for (Node node = this; node != null; node = node.getParent()) {
      inSight &= node.isVisible();
    }
    return inSight;
  }

  /** Puts the keyboard in a field, once the form shows what is selected as it is. */
  public void open(Field field) {
    uncover();
    opening = Optional.of(field);
    if (model.isPresent() && isSelected(List.of(model.get().entry()))) {
      whenSettled(_ -> openWaiting());
    } else if (several.filter(form -> isSelected(form.model().entries())).isPresent()) {
      openWaiting();
    }
  }

  private void openWaiting() {
    Optional<Field> field = opening;
    opening = Optional.empty();
    field.ifPresent(one -> several.ifPresentOrElse(form -> form.open(one), () -> form.open(one)));
  }

  private boolean isSelected(List<SelectedEntry> entries) {
    return selected.stream()
        .map(SelectedEntry::info)
        .toList()
        .equals(entries.stream().map(SelectedEntry::info).toList());
  }

  /** The form of several entries, as they were read last. */
  public Optional<SeveralModel> several() {
    return several.map(SeveralForm::model);
  }

  /**
   * Whether the form shows this entry and nothing else. While another selection or state is read,
   * the form has the entry of the former one, which a command must not be given.
   */
  public boolean isShowing(EntryInfo entry) {
    return selected.size() == 1
        && selected.getFirst().info() == entry
        && model.filter(shown -> !reading || shown.entry().info() == entry).isPresent();
  }

  /**
   * Commits what is typed, then hands the entry on as it is after that: for a command that comes
   * while the form is in use.
   */
  public void whenSettled(Consumer<SelectedEntry> work) {
    form.commit();
    run(work);
  }

  // --- Reading ---------------------------------------------------------------

  /**
   * @param after whether it is the state after the change that was on its way
   */
  private void load(boolean after) {
    if (session == null) {
      return;
    }
    List<SelectedEntry> entries = selected;
    SessionState state = session;
    Optional<InspectorModel> before = model;
    List<SelectedEntry> former = several.map(form -> form.model().entries()).orElse(List.of());
    settling |= after;
    slot.submit(
        () -> read(entries, state, before, former),
        loaded -> {
          boolean settled = settling;
          settling = false;
          show(loaded, settled);
        },
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.error("An entry could not be shown: {0}", LogValue.type(failure));
          settling = false;
          reading = false;
          showNothing();
        });
  }

  private Loaded read(
      List<SelectedEntry> entries,
      SessionState state,
      Optional<InspectorModel> before,
      List<SelectedEntry> together) {
    List<EntryInfo> known =
        Stream.of(entries.stream(), before.map(InspectorModel::entry).stream(), together.stream())
            .flatMap(some -> some)
            .map(SelectedEntry::info)
            .toList();
    EntryMatches matches =
        EntryMatches.between(
            known,
            known.stream()
                .map(entry -> entry.file().path())
                .distinct()
                .flatMap(path -> state.content().outline(path).stream())
                .toList());
    List<SelectedEntry> now =
        entries.stream()
            .flatMap(entry -> matches.now(entry.info()).stream())
            .map(SelectedEntry::new)
            .toList();
    if (now.isEmpty()) {
      return new Nothing();
    }
    if (now.size() == 1) {
      SelectedEntry entry = now.getFirst();
      boolean same =
          before
              .flatMap(former -> matches.now(former.entry().info()))
              .filter(former -> former == entry.info())
              .isPresent();
      return new One(InspectorModel.of(entry, state, messages), same);
    }
    List<EntryInfo> then =
        together.stream().flatMap(entry -> matches.now(entry.info()).stream()).toList();
    return new Several(
        SeveralModel.of(now, state, messages),
        then.equals(now.stream().map(SelectedEntry::info).toList()));
  }

  private void show(Loaded loaded, boolean settled) {
    reading = false;
    switch (loaded) {
      case Nothing _ -> showNothing();
      case Several(SeveralModel read, boolean same) -> {
        if (!same || several.isEmpty()) {
          leave();
          several =
              Optional.of(
                  new SeveralForm(
                      messages,
                      (entries, command) -> changer.change(entries, command, () -> load(false)),
                      dates));
        }
        several.get().show(read, session.today(), preferences().sections());
        fill(List.of(several.get()));
        openWaiting();
      }
      case One(InspectorModel read, boolean same) -> {
        if (!same) {
          leave();
          shown++;
          form.clear();
        } else if (settled) {
          busy = false;
        }
        model = Optional.of(read);
        form.show(read, !busy);
        if (!content.equals(List.of(form))) {
          fill(List.of(form));
        }
        if (opening.isPresent()) {
          run(_ -> openWaiting());
        }
        runWaiting();
      }
    }
  }

  private void showNothing() {
    leave();
    MessagePane message = new MessagePane(messages.text("empty.inspector.title"), "");
    fileLinks.ifPresent(links -> message.visibleProperty().bind(links.visibleProperty().not()));
    fill(fileLinks.isPresent() ? List.of(message, linksPage) : List.of(message));
  }

  /**
   * Sets the lists of what links here. Each shows itself if it is not empty.
   *
   * @param ofEntry a part of the form
   * @param ofFile shown while no entry is selected
   */
  public void setBacklinks(Node ofEntry, Node ofFile) {
    form.backlinks.getChildren().setAll(ofEntry);
    form.backlinks.managedProperty().bind(ofEntry.managedProperty());
    VBox content = new VBox(ofFile);
    content.getStyleClass().add("inspector-form");
    linksPage.setContent(content);
    linksPage.setFitToWidth(true);
    linksPage.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    linksPage.getStyleClass().add("page-scroll");
    linksPage.visibleProperty().bind(ofFile.visibleProperty());
    fileLinks = Optional.of(ofFile);
    if (selected.isEmpty()) {
      showNothing();
    }
  }

  /** The entry shown so far goes: what the user has asked for it is not lost. */
  private void leave() {
    several = Optional.empty();
    form.commit();
    model.ifPresent(former -> {
      List<Consumer<SelectedEntry>> left = List.copyOf(waiting);
      waiting.clear();
      left.forEach(work -> work.accept(former.entry()));
    });
    model = Optional.empty();
    busy = false;
  }

  // --- Changing --------------------------------------------------------------

  /** Runs something with the entry as it is once no change of it is on its way. */
  private void run(Consumer<SelectedEntry> work) {
    if (model.isEmpty()) {
      return;
    }
    waiting.add(work);
    runWaiting();
  }

  private void runWaiting() {
    while (!busy && !reading && model.isPresent() && !waiting.isEmpty()) {
      waiting.poll().accept(model.get().entry());
    }
  }

  /** Submits a change of the entry shown, as it is after those that are on their way. */
  private void submit(Function<SelectedEntry, Change> change) {
    run(entry -> submit(change.apply(entry)));
  }

  /** Submits a change of the entry shown; until its result is in sight, others wait. */
  private void submit(Change change) {
    busy = true;
    int asked = shown;
    submitter.submit(
        change,
        _ -> {
          if (asked == shown && model.isPresent()) {
            load(true);
          }
        });
  }

  private InspectorPreferences preferences() {
    return session.preferences().ui().inspector();
  }

  private boolean canEdit(InspectorModel entry) {
    return entry.obstacles().isEmpty() && !session.hasInvalidPreferences();
  }

  // --- One entry -------------------------------------------------------------

  /** The form. Its fields stay while the entry is the same, with what is typed in them. */
  private final class Form extends ScrollPane {
    private final VBox content = new VBox();
    private final VBox remarks = new VBox();
    private final DraftField title =
        new DraftField(
            messages,
            messages.text("inspector.title"),
            _ -> Optional.empty(),
            text -> submit(entry -> Change.title(entry, text)));
    private final ChoiceButton state = new ChoiceButton(messages.text("inspector.state"));
    private final ChoiceButton priority = new ChoiceButton(messages.text("inspector.priority"));
    private final Tags tags = new Tags();
    private final Button scheduled = date(PlanningKeyword.SCHEDULED);
    private final Button deadline = date(PlanningKeyword.DEADLINE);
    private final Label closed = value();
    private final Node closedRow = row(messages.text("inspector.closed"), closed);
    private final VBox properties = new VBox();
    private final Map<String, PropertyRow> rows = new LinkedHashMap<>();
    private final ChoiceButton add = new ChoiceButton(messages.text("inspector.property.add"));
    private final VBox addArea = new VBox(add);
    private final ClockSection clocks = new ClockSection(messages);
    private final StackPane backlinks = new StackPane();
    private final VBox log = new VBox();
    private final Button addNote = new Button(messages.text("inspector.log.add"));
    private final Button history = new Button(messages.text("history.entry.show"));
    private final TextField identifier = new SpokenField();
    private final Node identifierRow = row(messages.text("inspector.id"), identifier);
    private final Label category = value();
    private final Label file = value();
    private final Label path = value();
    private final Node pathRow = row(messages.text("inspector.path"), path);
    private final TextArea source = new SpokenArea();
    private final Button showSource = new Button();
    private final Button openSource = new Button(messages.text("inspector.source.open"));
    private final InspectorSections sections;

    /** Whether the preferences want the source in sight at first, as they were read last. */
    private boolean sourceAtFirst;

    /** Properties that the user is adding, by the form of their key in upper case. */
    private final Map<String, Property> added = new LinkedHashMap<>();

    Form() {
      getStyleClass().add("page-scroll");
      setFitToWidth(true);
      setHbarPolicy(ScrollBarPolicy.NEVER);
      content.getStyleClass().add("inspector-form");
      setContent(content);
      // A press beside the fields leaves them, and so commits.
      content.setOnMousePressed(_ -> content.requestFocus());
      title.getStyleClass().add("title-field");
      state.getStyleClass().add("state-choice");
      remarks.getStyleClass().add("inspector-lines");
      properties.getStyleClass().add("inspector-lines");
      addArea.getStyleClass().add("inspector-lines");
      log.getStyleClass().add("inspector-lines");
      add.getStyleClass().add("quiet-button");
      addNote.getStyleClass().add("quiet-button");
      addNote.setOnAction(_ -> submit(Change::note));
      history.getStyleClass().add("quiet-button");
      history.setVisible(false);
      history.setManaged(false);
      identifier.setEditable(false);
      identifier.getStyleClass().add("plain-field");
      identifier.setAccessibleText(messages.text("inspector.id"));
      source.setEditable(false);
      source.getStyleClass().add("source-text");
      source.setAccessibleText(messages.text("inspector.source"));
      showSource.getStyleClass().add("quiet-button");
      showSource.setOnAction(_ -> showSource(!source.isVisible()));
      openSource.getStyleClass().add("quiet-button");
      openSource.setOnAction(_ -> whenSettled(onOpenSource));
      showSource(false);
      Map<Section, List<Node>> parts = new EnumMap<>(Section.class);
      parts.put(Section.STATE, List.of(row(messages.text("inspector.state"), state)));
      parts.put(Section.PRIORITY, List.of(row(messages.text("inspector.priority"), priority)));
      parts.put(Section.TAGS, List.of(row(messages.text("inspector.tags"), tags)));
      parts.put(
          Section.DATES,
          List.of(
              row(messages.text("inspector.scheduled"), scheduled),
              row(messages.text("inspector.deadline"), deadline),
              closedRow));
      parts.put(Section.PROPERTIES, List.of(heading("inspector.properties"), properties, addArea));
      parts.put(Section.CLOCK, List.of(clocks));
      parts.put(Section.LINKS, List.of(backlinks));
      parts.put(Section.LOG, List.of(heading("inspector.log"), log, addNote, history));
      parts.put(
          Section.PLACE,
          List.of(
              heading("inspector.place"),
              row(messages.text("inspector.category"), category),
              row(messages.text("inspector.file"), file),
              pathRow,
              identifierRow));
      parts.put(Section.SOURCE, List.of(showSource, source, openSource));
      sections = new InspectorSections(content, List.of(remarks, title), parts);
    }

    /** Forgets what was typed for another entry. */
    void clear() {
      added.clear();
      rows.clear();
      properties.getChildren().clear();
      addArea.getChildren().setAll(add);
      tags.clear();
      sections.forgetOpened();
      showSource(sourceAtFirst);
      setVvalue(0);
    }

    void open(Field field) {
      sections.open(field.section());
      switch (field) {
        case STATE -> SeveralForm.open(state);
        case PRIORITY -> SeveralForm.open(priority);
        case TAGS -> tags.other.field().requestFocus();
        case PROPERTY -> SeveralForm.open(add);
      }
    }

    /** Commits every draft. */
    void commit() {
      title.commit();
      List.copyOf(rows.values()).forEach(PropertyRow::commit);
    }

    /**
     * @param settled whether no change is on its way: the fields then show what the file has
     */
    void show(InspectorModel entry, boolean settled) {
      boolean writable = canEdit(entry);
      sections.show(preferences().sections());
      if (preferences().showSource() != sourceAtFirst) {
        // What the user has chosen since holds until the preferences say something else.
        sourceAtFirst = preferences().showSource();
        showSource(sourceAtFirst);
      }
      if (settled) {
        remarks
            .getChildren()
            .setAll(
                (session.hasInvalidPreferences()
                        ? Stream.of(messages.text("write.blocked.invalid-preferences"))
                        : entry.obstacles().stream()
                            .map(reason ->
                                messages.text("write.reason.read-only")
                                    + " "
                                    + ReadOnlyTexts.text(reason, messages)))
                    .map(InspectorPane::remark)
                    .toList());
        title.show(entry.title(), writable);
        showState(entry, writable);
        showPriority(entry, writable);
        tags.show(entry, writable);
        showProperties(entry, writable);
        addNote.setDisable(!writable);
      }
      showDate(scheduled, "inspector.scheduled", entry.scheduled(), writable);
      showDate(deadline, "inspector.deadline", entry.deadline(), writable);
      closed.setText(date(entry.closed()));
      visible(closedRow, entry.closed().isPresent());
      clocks.show(entry.clocks());
      showLog(entry);
      category.setText(entry.category());
      file.setText(entry.file().getFileName().toString());
      path.setText(String.join(" › ", entry.path()));
      visible(pathRow, !entry.path().isEmpty());
      identifier.setText(entry.identifier().orElse(""));
      visible(identifierRow, entry.identifier().isPresent());
      source.setText(entry.source());
      source.setPrefRowCount(Math.clamp(entry.source().lines().count() + 1, 3, 16));
    }

    private void showState(InspectorModel entry, boolean writable) {
      List<Choice> choices = new ArrayList<>();
      for (KeywordMark word : entry.states()) {
        choices.add(
            new Choice(
                messages,
                word.word(),
                word.key(),
                entry.state().map(KeywordMark::word).filter(word.word()::equals).isPresent(),
                () -> choose(state, shown -> Change.state(shown, Optional.of(word.word())))));
      }
      choices.add(
          new Choice(
              messages.text("inspector.state.none"),
              entry.state().isEmpty(),
              () -> choose(state, shown -> Change.state(shown, Optional.empty()))));
      state.show(
          entry.state().map(KeywordMark::word).orElse(messages.text("inspector.state.none")),
          choices);
      entry.state().map(KeywordMark::tint).orElse(Tint.NEUTRAL).apply(state);
      ready(state, writable);
    }

    private void showPriority(InspectorModel entry, boolean writable) {
      List<Choice> choices = new ArrayList<>();
      for (PriorityChoice one : entry.priorities()) {
        choices.add(
            new Choice(
                one.text(),
                entry.priority().filter(one::equals).isPresent(),
                () -> choose(priority, shown -> Change.priority(shown, Optional.of(one.value())))));
      }
      // Org refuses to remove what is not there.
      choices.add(
          new Choice(
              messages.text("inspector.priority.none"),
              entry.priority().isEmpty(),
              () -> {
                if (entry.priority().isPresent()) {
                  choose(priority, shown -> Change.priority(shown, Optional.empty()));
                }
              }));
      priority.show(
          entry
              .priority()
              .map(PriorityChoice::text)
              .orElse(messages.text("inspector.priority.none")),
          choices);
      ready(priority, writable);
    }

    private void showProperties(InspectorModel entry, boolean writable) {
      Map<String, Property> wanted = new LinkedHashMap<>();
      entry.properties().forEach(one -> wanted.put(Settings.propertyKey(one.key()), one));
      // What was being added is there now, or goes on.
      added.keySet().removeAll(wanted.keySet());
      added.forEach(wanted::putIfAbsent);
      rows.keySet().retainAll(wanted.keySet());
      wanted.forEach((key, property) -> {
        PropertyRow row = rows.get(key);
        if (row == null || !row.fits(property)) {
          row = new PropertyRow(property);
          rows.put(key, row);
        }
        row.show(property, writable, added.containsKey(key));
      });
      List<Node> nodes = wanted.keySet().stream().map(rows::get).collect(Collectors.toList());
      if (!properties.getChildren().equals(nodes)) {
        properties.getChildren().setAll(nodes);
      }
      List<Choice> choices = new ArrayList<>();
      for (Property one : entry.addable()) {
        if (!one.readOnly() && !added.containsKey(Settings.propertyKey(one.key()))) {
          choices.add(new Choice(one.label(), false, () -> begin(one)));
        }
      }
      choices.add(new Choice(messages.text("inspector.property.other"), false, this::askName));
      add.show(messages.text("inspector.property.add"), choices);
      add.setDisable(!writable);
    }

    /** Opens the editor of a property that the entry does not have yet. */
    private void begin(Property property) {
      InspectorModel entry = model.orElseThrow();
      String key = Settings.propertyKey(property.key());
      added.put(key, property);
      showProperties(entry, canEdit(entry));
      rows.get(key).requestFocus();
    }

    private void askName() {
      TextField name = new SpokenField();
      name.setPromptText(messages.text("inspector.property.name"));
      name.setAccessibleText(messages.text("inspector.property.name"));
      name.getStyleClass().add("property-name-field");
      Runnable end = () -> addArea.getChildren().setAll(add);
      name.setOnAction(_ -> {
        String key = name.getText().strip();
        end.run();
        if (!key.isEmpty()) {
          begin(InspectorModel.property(model.orElseThrow().entry().info(), key));
        }
      });
      name.focusedProperty()
          .addListener((_, _, focused) -> {
            if (!focused) {
              end.run();
            }
          });
      addArea.getChildren().setAll(name);
      name.requestFocus();
    }

    private void forget(String key) {
      added.remove(Settings.propertyKey(key));
      model.ifPresent(entry -> showProperties(entry, canEdit(entry)));
    }

    private void showLog(InspectorModel entry) {
      log.getChildren().clear();
      if (entry.log().isEmpty()) {
        log.getChildren().add(faint(messages.text("inspector.log.empty")));
      }
      for (InspectorModel.LogLine line : entry.log()) {
        VBox lines = new VBox(wrapped(line.text(), "log-text"), wrapped(line.when(), "log-when"));
        if (!line.note().isEmpty()) {
          lines.getChildren().add(wrapped(line.note(), "log-note"));
        }
        lines.getStyleClass().add("log-line");
        log.getChildren().add(lines);
      }
    }

    private void showSource(boolean show) {
      visible(source, show);
      visible(openSource, show);
      showSource.setText(messages.text(show ? "inspector.source.hide" : "inspector.source.show"));
    }

    private Button date(PlanningKeyword which) {
      Button button = new Button();
      button.getStyleClass().add("date-field");
      button.setMnemonicParsing(false);
      button.setMaxWidth(Double.MAX_VALUE);
      button.setOnAction(
          _ -> run(entry -> dates.edit(List.of(entry), new DateEditor.Planned(which), button)));
      return button;
    }

    private void showDate(Button button, String name, Optional<DateMark> mark, boolean writable) {
      button.setText(date(mark));
      button.setAccessibleText(
          mark.map(DateMark::spoken)
              .orElseGet(() -> messages.text(name) + ", " + messages.text("inspector.none")));
      button.setDisable(!writable);
    }

    private String date(Optional<DateMark> mark) {
      return mark.map(DateMark::text).orElse(messages.text("inspector.none"));
    }
  }

  /** Submits a choice; the button shows it once the file has it. Another one waits for that. */
  private void choose(ChoiceButton button, Function<SelectedEntry, Change> change) {
    // Emacs too asks for the same state again: the engine answers that there is nothing to do.
    button.pseudoClassStateChanged(WAITING, true);
    submit(change);
  }

  private static void ready(ChoiceButton button, boolean enabled) {
    button.pseudoClassStateChanged(WAITING, false);
    button.setDisable(!enabled);
  }

  // --- Properties ------------------------------------------------------------

  /**
   * The name of a property, the editor of its type, what removes it, and what there is to say of
   * its value: where it comes from, and whether it matches the type.
   */
  private final class PropertyRow extends VBox {
    private final PropertyEditor editor;
    private final Label origin = faint("");
    private final Label notice = remark("");
    private final Button remove = new Button();
    private Property property;
    private boolean isNew;

    PropertyRow(Property property) {
      this.property = property;
      getStyleClass().add("property-row");
      setAccessibleText(property.label());
      editor = new PropertyEditor(messages, input(), property, this::submitText);
      editor.setOnDropped(() -> {
        if (isNew) {
          form.forget(this.property.key());
        }
      });
      remove.setGraphic(Icon.CLOSE.node());
      remove.getStyleClass().addAll("icon-button", "small-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      remove.setMinHeight(Region.USE_PREF_SIZE);
      remove.setAccessibleText(messages.text("inspector.property.delete", property.label()));
      remove.setOnAction(_ -> delete());
      HBox.setHgrow(editor, Priority.ALWAYS);
      HBox line = new HBox(editor, remove);
      line.getStyleClass().add("property-line");
      getChildren().addAll(name(property.label()), line, origin, notice);
    }

    /** Whether the editor is the one of a property. */
    boolean fits(Property other) {
      return editor.fits(other);
    }

    void show(Property now, boolean writable, boolean isNew) {
      property = now;
      this.isNew = isNew;
      PropertyInput input = input();
      editor.show(input, now, isNew, writable && !now.readOnly());
      editor.pseudoClassStateChanged(INHERITED, now.origin().isPresent());
      origin.setText(now.origin().orElse(""));
      visible(origin, now.origin().isPresent());
      Optional<String> mismatch = input.notice(now);
      notice.setText(mismatch.orElse(""));
      visible(notice, mismatch.isPresent());
      // What is inherited is removed where it is.
      visible(remove, now.origin().isEmpty());
      remove.setDisable(!isNew && (!writable || now.readOnly()));
    }

    void commit() {
      editor.commit();
    }

    @Override
    public void requestFocus() {
      editor.requestFocus();
    }

    /** The value goes to the entry shown, also if it had one from above. */
    private void submitText(String value) {
      String key = property.key();
      submit(entry -> Change.property(entry, key, value));
    }

    private void delete() {
      if (isNew) {
        form.forget(property.key());
      } else {
        remove.setDisable(true);
        String key = property.key();
        submit(entry -> Change.withoutProperty(entry, key));
      }
    }
  }

  private PropertyInput input() {
    return new PropertyInput(messages, session.today());
  }

  // --- Tags ------------------------------------------------------------------

  /** The tags of the entry, and those that it can be given. */
  private final class Tags extends VBox {
    private final WordFlow pills = new WordFlow();
    private final ChoiceButton offer = new ChoiceButton(messages.text("inspector.tags.add"));
    private final DraftField other =
        new DraftField(
            messages,
            messages.text("inspector.tags.other"),
            text ->
                typed(text).stream().allMatch(SetTags::isTag)
                    ? Optional.empty()
                    : Optional.of(messages.text("inspector.tags.invalid")),
            text -> add(typed(text)));
    private final Label unlisted = faint("");
    private final Label exclusive = faint("");
    private List<String> names = List.of();
    private List<String> offered = List.of();

    /** The tags that the last addition takes off, as one of their group came. */
    private List<String> replaced = List.of();

    Tags() {
      getStyleClass().add("inspector-lines");
      pills.getStyleClass().add("word-flow");
      offer.getStyleClass().add("quiet-button");
      other.field().setPromptText(messages.text("inspector.tags.other"));
      other.field().textProperty().addListener((_, _, _) -> showUnlisted());
      getChildren().addAll(pills, exclusive, offer, other, unlisted);
      visible(exclusive, false);
    }

    private static List<String> typed(String text) {
      return BETWEEN_TAGS.splitAsStream(text).filter(tag -> !tag.isEmpty()).distinct().toList();
    }

    /** A tag that is in no list is accepted, and may be a slip (plan/CONFIG.md §3). */
    private void showUnlisted() {
      List<String> others =
          typed(other.field().getText()).stream()
              .filter(tag -> SetTags.isTag(tag) && !offered.contains(tag))
              .toList();
      visible(unlisted, !others.isEmpty());
      unlisted.setText(messages.text("inspector.tags.unlisted", String.join(", ", others)));
    }

    void clear() {
      other.show("", false);
      replaced = List.of();
    }

    /** Says which tags went by themselves, once they have gone and until they come back. */
    private void showExclusive() {
      boolean gone = !replaced.isEmpty() && names.stream().noneMatch(replaced::contains);
      visible(exclusive, gone);
      exclusive.setText(messages.text("inspector.tags.exclusive", String.join(", ", replaced)));
    }

    void show(InspectorModel entry, boolean enabled) {
      names = entry.ownTags().stream().map(TagMark::name).toList();
      offered = entry.offeredTags().stream().map(TagSettings.Offered::tag).toList();
      pills.getChildren().clear();
      entry.ownTags().forEach(tag -> pills.getChildren().add(pill(tag, enabled)));
      for (TagMark tag : entry.inheritedTags()) {
        TagPill pill = new TagPill();
        pill.show(tag);
        pill.getStyleClass().add("inherited");
        pill.setAccessibleText(messages.text("inspector.tags.inherited", tag.name()));
        pills.getChildren().add(pill);
      }
      if (pills.getChildren().isEmpty()) {
        pills.getChildren().add(faint(messages.text("inspector.none")));
      }
      offer.show(
          messages.text("inspector.tags.offer"),
          entry.offeredTags().stream()
              .map(tag ->
                  new Choice(
                      messages,
                      tag.tag(),
                      tag.key(),
                      names.contains(tag.tag()),
                      () -> toggle(tag.tag())))
              .toList());
      ready(offer, enabled && !offer.getItems().isEmpty());
      other.show("", enabled);
      // On a file that cannot be written, two more disabled controls would say nothing.
      visible(offer, enabled && !offer.getItems().isEmpty());
      visible(other, enabled);
      showUnlisted();
      showExclusive();
    }

    private Node pill(TagMark tag, boolean enabled) {
      TagPill pill = new TagPill();
      pill.show(tag);
      if (!enabled) {
        return pill;
      }
      Button remove = new Button();
      remove.setGraphic(Icon.CLOSE.node());
      remove.getStyleClass().addAll("icon-button", "small-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      remove.setMinHeight(Region.USE_PREF_SIZE);
      remove.setAccessibleText(messages.text("inspector.tags.remove", tag.name()));
      remove.setOnAction(_ -> remove(tag.name()));
      // The name of the row stands beside the first line of tags.
      HBox box =
          new HBox(pill, remove) {
            @Override
            public double getBaselineOffset() {
              return pill.getLayoutY() + pill.getBaselineOffset();
            }
          };
      box.getStyleClass().add("property-line");
      return box;
    }

    private void add(List<String> tags) {
      if (names.containsAll(tags)) {
        other.show("", true);
        return;
      }
      change(entry -> {
        List<String> after = entry.file().settings().tags().added(entry.ownTags(), tags);
        replaced = ownTags(entry).filter(tag -> !after.contains(tag)).distinct().toList();
        return after;
      });
    }

    /** What the menu does: a tag that the entry has goes. */
    private void toggle(String tag) {
      if (names.contains(tag)) {
        remove(tag);
      } else {
        add(List.of(tag));
      }
    }

    private void remove(String tag) {
      change(entry -> ownTags(entry).filter(name -> !name.equals(tag)).toList());
    }

    /**
     * Submits the whole list, made from the tags that the entry has by then: another change of them
     * may be on its way.
     */
    private void change(Function<EntryInfo, List<String>> tags) {
      offer.pseudoClassStateChanged(WAITING, true);
      replaced = List.of();
      submit(entry -> Change.tags(entry, tags.apply(entry.info())));
    }

    private static Stream<String> ownTags(EntryInfo entry) {
      return entry.ownTags().stream();
    }
  }

  // --- Parts -----------------------------------------------------------------

  private Label heading(String key) {
    Label label = new Label(messages.text(key));
    label.getStyleClass().add("inspector-section");
    return label;
  }

  private static HBox row(String name, Node editor) {
    Label label = name(name);
    label.setMinWidth(Region.USE_PREF_SIZE);
    HBox.setHgrow(editor, Priority.ALWAYS);
    HBox row = new HBox(label, editor);
    row.getStyleClass().add("inspector-row");
    return row;
  }

  private static Label name(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("field-name");
    return label;
  }

  private static Label value() {
    Label label = new Label();
    label.getStyleClass().add("field-value");
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    return label;
  }

  private static Label remark(String text) {
    return wrapped(text, "inspector-remark");
  }

  private static Label faint(String text) {
    return wrapped(text, "inspector-faint");
  }

  private static Label wrapped(String text, String styleClass) {
    Label label = new Label(text);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    label.getStyleClass().add(styleClass);
    return label;
  }

  private static void visible(Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }
}
