package orgami.app.views;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.controls.DraftField;
import orgami.app.controls.MessagePane;
import orgami.app.controls.TagPill;
import orgami.app.i18n.Messages;
import orgami.app.model.DateMark;
import orgami.app.model.EntryMatches;
import orgami.app.model.InspectorModel;
import orgami.app.model.InspectorModel.PriorityChoice;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.TagMark;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.theme.Tint;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.DateEditor;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.SetTags;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.Settings;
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

  /** What separates the tags that are typed at once, as at the prompt of Org. */
  private static final Pattern BETWEEN_TAGS = Pattern.compile("[\\s:,]+");

  /** Makes the changes that the inspector asks for. */
  @FunctionalInterface
  public interface Submitter {
    /**
     * @param done runs once the state of the session has them, or once they are refused
     */
    void submit(List<Change> changes, Consumer<List<Outcome>> done);
  }

  /** What was read for a selection. */
  private sealed interface Loaded {}

  private record Nothing() implements Loaded {}

  /**
   * @param same whether it is the entry that is shown already
   */
  private record One(InspectorModel model, boolean same) implements Loaded {}

  /**
   * @param states the keywords that every entry accepts
   */
  private record Several(List<SelectedEntry> entries, List<String> states, boolean writable)
      implements Loaded {}

  private final Messages messages;
  private final Submitter submitter;
  private final DateEditor dates;
  private final Background.Slot slot;
  private final Form form;

  private List<SelectedEntry> selected = List.of();
  private SessionState session;

  /** The entry of the form; empty if the form is not shown. */
  private Optional<InspectorModel> model = Optional.empty();

  /** Whether a change of the entry shown is on its way, or the state after it. */
  private boolean busy;

  /** Whether what is being read was asked for after the change: then a later one is as well. */
  private boolean settling;

  /** Counts the entries shown, to know the answers that concern a former one. */
  private int shown;

  private Consumer<SelectedEntry> onOpenSource = _ -> {};

  /** What waits for the state after the change that is on its way. */
  private final Deque<Consumer<SelectedEntry>> waiting = new ArrayDeque<>();

  public InspectorPane(
      Background background, Messages messages, Submitter submitter, DateEditor dates) {
    this.messages = messages;
    this.submitter = submitter;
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
    selected = List.copyOf(entries);
    session = state;
    load(false);
  }

  /** Sets what opens the text of the entry in the editor, from its source. */
  public void setOnOpenSource(Consumer<SelectedEntry> action) {
    onOpenSource = action;
  }

  /** The entry of the form, as it was read last. */
  public Optional<InspectorModel> model() {
    return model;
  }

  /** Returns the field of a planned date, if the form is in sight. */
  public Optional<Node> dateField(PlanningKeyword which) {
    return model.isPresent() && isInSight()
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

  /** Puts the keyboard where tags are typed, once the form shows the entry as it is. */
  public void editTags() {
    whenSettled(_ -> form.tags.other.field().requestFocus());
  }

  /** Whether the form shows this entry and nothing else. */
  public boolean isShowing(EntryInfo entry) {
    return selected.size() == 1 && model.isPresent() && selected.getFirst().info() == entry;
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
    settling |= after;
    slot.submit(
        () -> read(entries, state, before),
        loaded -> {
          boolean settled = settling;
          settling = false;
          show(loaded, settled);
        },
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.error("An entry could not be shown: {0}", LogValue.type(failure));
          settling = false;
          showNothing();
        });
  }

  private Loaded read(
      List<SelectedEntry> entries, SessionState state, Optional<InspectorModel> before) {
    List<EntryInfo> known =
        Stream.concat(entries.stream(), before.map(InspectorModel::entry).stream())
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
    Set<String> states = new LinkedHashSet<>(states(now.getFirst()));
    now.forEach(entry -> states.retainAll(states(entry)));
    boolean writable =
        !state.hasInvalidPreferences()
            && now.stream()
                .map(entry -> state.content().files().get(entry.path()))
                .allMatch(file -> file != null && file.readOnlyReasons().isEmpty());
    return new Several(now, List.copyOf(states), writable);
  }

  private static List<String> states(SelectedEntry entry) {
    return entry.file().settings().keywords().words();
  }

  private void show(Loaded loaded, boolean settled) {
    switch (loaded) {
      case Nothing _ -> showNothing();
      case Several several -> {
        leave();
        getChildren().setAll(new SeveralEntries(several));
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
        if (getChildren().size() != 1 || getChildren().getFirst() != form) {
          getChildren().setAll(form);
        }
        runWaiting();
      }
    }
  }

  private void showNothing() {
    leave();
    getChildren().setAll(new MessagePane(messages.text("empty.inspector.title"), ""));
  }

  /** The entry shown so far goes: what the user has asked for it is not lost. */
  private void leave() {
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
    while (!busy && model.isPresent() && !waiting.isEmpty()) {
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
        List.of(change),
        _ -> {
          if (asked == shown && model.isPresent()) {
            load(true);
          }
        });
  }

  private boolean canEdit(InspectorModel entry) {
    return entry.obstacles().isEmpty() && !session.hasInvalidPreferences();
  }

  // --- Several entries -------------------------------------------------------

  /** What applies to all the entries that are selected. */
  private final class SeveralEntries extends VBox {
    SeveralEntries(Several several) {
      getStyleClass().add("inspector-form");
      Label count = new Label(messages.count("inspector.several", several.entries().size()));
      count.getStyleClass().add("inspector-heading");
      count.setWrapText(true);
      ChoiceButton state = new ChoiceButton(messages.text("inspector.state"));
      state.getStyleClass().add("state-choice");
      List<Choice> choices = new ArrayList<>();
      for (String word : several.states()) {
        choices.add(new Choice(word, false, () -> change(state, several, Optional.of(word))));
      }
      choices.add(
          new Choice(
              messages.text("inspector.state.none"),
              false,
              () -> change(state, several, Optional.empty())));
      state.show(messages.text("inspector.several.state"), choices);
      state.setDisable(!several.writable());
      getChildren().addAll(count, row(messages.text("inspector.state"), state));
      if (!several.writable()) {
        getChildren().add(remark(messages.text("inspector.several.read-only")));
      }
    }

    private void change(ChoiceButton button, Several several, Optional<String> state) {
      button.setDisable(true);
      button.pseudoClassStateChanged(WAITING, true);
      submitter.submit(
          several.entries().stream().map(entry -> Change.state(entry, state)).toList(),
          _ -> load(false));
    }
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
    private final VBox log = new VBox();
    private final Button addNote = new Button(messages.text("inspector.log.add"));
    private final TextField identifier = new TextField();
    private final Node identifierRow = row(messages.text("inspector.id"), identifier);
    private final Label category = value();
    private final Label file = value();
    private final Label path = value();
    private final Node pathRow = row(messages.text("inspector.path"), path);
    private final TextArea source = new TextArea();
    private final Button showSource = new Button();
    private final Button openSource = new Button(messages.text("inspector.source.open"));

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
      content
          .getChildren()
          .addAll(
              remarks,
              title,
              row(messages.text("inspector.state"), state),
              row(messages.text("inspector.priority"), priority),
              row(messages.text("inspector.tags"), tags),
              row(messages.text("inspector.scheduled"), scheduled),
              row(messages.text("inspector.deadline"), deadline),
              closedRow,
              heading("inspector.properties"),
              properties,
              addArea,
              clocks,
              heading("inspector.log"),
              log,
              addNote,
              heading("inspector.place"),
              row(messages.text("inspector.category"), category),
              row(messages.text("inspector.file"), file),
              pathRow,
              identifierRow,
              showSource,
              source,
              openSource);
    }

    /** Forgets what was typed for another entry. */
    void clear() {
      added.clear();
      rows.clear();
      properties.getChildren().clear();
      addArea.getChildren().setAll(add);
      tags.clear();
      showSource(false);
      setVvalue(0);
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
                word.word(),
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
      TextField name = new TextField();
      name.setPromptText(messages.text("inspector.property.name"));
      name.setAccessibleText(messages.text("inspector.property.name"));
      name.getStyleClass().add("property-name-field");
      Runnable end = () -> addArea.getChildren().setAll(add);
      name.setOnAction(_ -> {
        String key = name.getText().strip();
        end.run();
        if (!key.isEmpty()) {
          begin(
              new Property(
                  key,
                  key,
                  "",
                  PropertyDefinition.of(model.orElseThrow().entry().info(), key),
                  true,
                  false));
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
          mark.map(DateMark::description)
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

  /** The name of a property, the editor of its type, and what removes it. */
  private final class PropertyRow extends VBox {
    private final Property first;
    private final Optional<DraftField> field;
    private final Optional<ChoiceButton> choice;
    private final Button remove = new Button();
    private Property property;
    private boolean isNew;

    PropertyRow(Property property) {
      this.first = property;
      this.property = property;
      getStyleClass().add("property-row");
      setAccessibleText(property.label());
      Node editor;
      if (isChoice(property)) {
        ChoiceButton button = new ChoiceButton(property.label());
        editor = button;
        choice = Optional.of(button);
        field = Optional.empty();
      } else {
        DraftField text =
            new DraftField(messages, property.label(), this::problem, this::submitText);
        text.setOnDropped(() -> {
          if (isNew) {
            form.forget(this.property.key());
          }
        });
        String example = "property.example." + property.definition().type().word();
        text.field().setPromptText(messages.text(example));
        editor = text;
        choice = Optional.empty();
        field = Optional.of(text);
      }
      remove.setGraphic(Icon.CLOSE.node());
      remove.getStyleClass().addAll("icon-button", "small-button");
      remove.setAccessibleText(messages.text("inspector.property.delete", property.label()));
      remove.setOnAction(_ -> delete());
      HBox.setHgrow(editor, Priority.ALWAYS);
      HBox line = new HBox(editor, remove);
      line.getStyleClass().add("property-line");
      getChildren().addAll(name(property.label()), line);
    }

    private static boolean isChoice(Property property) {
      return property.definition().type() == TypedProperty.Type.ENUM
          && !property.definition().open();
    }

    /** Whether the editor is the one of a property. */
    boolean fits(Property other) {
      return other.key().equals(first.key())
          && other.label().equals(first.label())
          && other.definition().type() == first.definition().type()
          && isChoice(other) == isChoice(first);
    }

    void show(Property now, boolean writable, boolean isNew) {
      property = now;
      this.isNew = isNew;
      boolean enabled = writable && !now.readOnly();
      field.ifPresent(text -> text.show(now.value(), enabled));
      choice.ifPresent(button -> {
        List<Choice> choices =
            now.definition().values().stream()
                .map(value ->
                    new Choice(
                        value,
                        !isNew && value.equals(now.value()),
                        () -> choose(button, entry -> Change.property(entry, now.key(), value))))
                .toList();
        button.show(isNew ? messages.text("inspector.property.choose") : now.value(), choices);
        ready(button, enabled);
      });
      remove.setDisable(!isNew && (!writable || now.readOnly()));
    }

    void commit() {
      field.ifPresent(DraftField::commit);
    }

    @Override
    public void requestFocus() {
      field.ifPresent(text -> text.field().requestFocus());
      choice.ifPresent(Node::requestFocus);
    }

    /** What does not match the type is explained here, and never submitted. */
    private Optional<String> problem(String text) {
      return property.definition().parse(text.strip()).isPresent()
          ? Optional.empty()
          : Optional.of(messages.text("property.invalid." + property.definition().type().word()));
    }

    private void submitText(String text) {
      String value =
          property
              .definition()
              .parse(text.strip())
              .map(typed -> property.definition().formatOver(property.value(), typed))
              .orElse(text);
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

  // --- Tags ------------------------------------------------------------------

  /** The tags of the entry, and those that it can be given. */
  private final class Tags extends VBox {
    private final FlowPane pills = new FlowPane();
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
    private List<String> names = List.of();
    private List<String> offered = List.of();

    Tags() {
      getStyleClass().add("inspector-lines");
      pills.getStyleClass().add("word-flow");
      offer.getStyleClass().add("quiet-button");
      other.field().setPromptText(messages.text("inspector.tags.other"));
      other.field().textProperty().addListener((_, _, _) -> showUnlisted());
      getChildren().addAll(pills, offer, other, unlisted);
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
    }

    void show(InspectorModel entry, boolean enabled) {
      names = entry.ownTags().stream().map(TagMark::name).toList();
      offered = entry.offeredTags();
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
          messages.text("inspector.tags.add"),
          entry.offeredTags().stream()
              .filter(tag -> !names.contains(tag))
              .map(tag -> new Choice(tag, false, () -> add(List.of(tag))))
              .toList());
      ready(offer, enabled && !offer.getItems().isEmpty());
      other.show("", enabled);
      // On a file that cannot be written, two more disabled controls would say nothing.
      visible(offer, enabled && !offer.getItems().isEmpty());
      visible(other, enabled);
      showUnlisted();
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
      remove.setAccessibleText(messages.text("inspector.tags.remove", tag.name()));
      remove.setOnAction(
          _ -> change(entry -> ownTags(entry).filter(name -> !name.equals(tag.name())).toList()));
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

    /** The tags that the entry has keep their order; the new ones come after them. */
    private void add(List<String> tags) {
      if (names.containsAll(tags)) {
        other.show("", true);
        return;
      }
      change(entry ->
          Stream.concat(ownTags(entry), tags.stream().filter(tag -> !entry.ownTags().contains(tag)))
              .toList());
    }

    /**
     * Submits the whole list, made from the tags that the entry has by then: another change of them
     * may be on its way.
     */
    private void change(Function<EntryInfo, List<String>> tags) {
      offer.pseudoClassStateChanged(WAITING, true);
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
