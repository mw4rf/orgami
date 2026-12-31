package orgami.app.history;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.WordFlow;
import orgami.app.history.MergeQuestions.Key;
import orgami.app.history.MergeQuestions.Kind;
import orgami.app.history.MergeQuestions.Note;
import orgami.app.history.MergeQuestions.Question;
import orgami.app.history.MergeQuestions.Sight;
import orgami.app.history.MergeQuestions.Version;
import orgami.app.i18n.Messages;
import orgami.app.work.Background;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.Defect;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;

/**
 * The notes that two machines have changed, each entry in conflict as both have it, and what to
 * keep of it. Escape is Later. Used on the JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>Nothing is written before every choice is made and Merge is pressed, and then only by
 *       {@link Host#resolve}. No button is the default one.
 *   <li>What is merged is what is shown: Merge first asks for both sides as they are, and if one
 *       has moved since, the two are compared again, the choices for what is the same to the
 *       character are kept, and Merge has to be pressed again.
 *   <li>The texts are in memory only.
 * </ul>
 */
public final class ConflictSheet extends VBox {
  /** What the window does for it. All of it is on the JavaFX Application Thread. */
  public interface Host {
    /** Those in force. */
    Preferences preferences();

    LocalDate today();

    /** What the window calls a file. */
    String name(Path file);

    /** What waits for a choice. */
    ReadOnlyObjectProperty<Optional<NeedsChoice>> conflict();

    /** Merges and sends, as {@code Session.resolveConflict}. */
    void resolve(
        NeedsChoice.Sides sides,
        Map<String, FileResolution> resolutions,
        Consumer<SyncResult> done);

    /** Compares both sides as they are now, as {@code Session.rehearseAgain}. */
    void rehearse(Consumer<Optional<NeedsChoice>> done);

    /** Says why nothing was merged, and what to do about it. */
    String explain(SyncFailure failure);
  }

  /** What the sheet waits for. */
  private enum Work {
    NONE,
    COMPARING,
    MERGING
  }

  private static final PseudoClass PROBLEM = PseudoClass.getPseudoClass("problem");

  /** Under this width the two sides are one above the other. */
  private static final double SIDE_BY_SIDE = 760;

  private final Messages messages;
  private final Host host;
  private final Runnable close;
  private final Background.Slot reading;
  private final Background.Slot joining;
  private final ChangeListener<Optional<NeedsChoice>> moved = (_, _, now) -> moved(now);

  private final MergeChoices choices = new MergeChoices();

  /** Empty until the first texts are read, and once nothing is left to choose. */
  private Optional<MergeQuestions> questions = Optional.empty();

  /** The last one that was read, or is being read. */
  private Optional<NeedsChoice> latest = Optional.empty();

  private Work work = Work.COMPARING;

  /** Why the last attempt has merged nothing; empty once something else is done. */
  private String problem = "";

  private boolean closed;

  /** The question that had the focus before its buttons were disabled. */
  private Optional<Key> focused = Optional.empty();

  /** Whether the two sides are one above the other; arranged when the sheet has its width. */
  private boolean stacked;

  private final Label merged = label("", "sheet-text");
  private final Label again = label("", "conflict-again");
  private final Label status = label("", "conflict-status");
  private final VBox list = new VBox();
  private final ScrollPane scroll = new ScrollPane(list);
  private final Button merge;
  private final Button later;
  private final Map<Key, QuestionBox> boxes = new HashMap<>();
  private final List<NoteBox> notes = new ArrayList<>();

  /**
   * @param close asked for once, by Later or when the merge is made
   */
  public ConflictSheet(Background background, Messages messages, Host host, Runnable close) {
    this.messages = messages;
    this.host = host;
    this.close = close;
    this.reading = background.slot();
    this.joining = background.slot();
    getStyleClass().addAll("sheet", "conflict-sheet");

    list.getStyleClass().add("conflict-list");
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.setMinHeight(0);
    VBox.setVgrow(scroll, Priority.ALWAYS);

    merge = new Button(messages.text("conflict.merge"));
    merge.getStyleClass().add("primary-button");
    merge.setOnAction(_ -> merge());
    later = new Button(messages.text("conflict.later"));
    later.setAccessibleHelp(messages.text("conflict.later.help"));
    later.setTooltip(new Tooltip(messages.text("conflict.later.help")));
    later.setOnAction(_ -> later());
    FlowPane actions = new FlowPane(merge, later);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(messages.text("conflict.title"), "sheet-title"),
            label(messages.text("conflict.text"), "sheet-text"),
            merged,
            again,
            scroll,
            status,
            actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            later();
          }
        });
    set(merged, "");
    set(again, "");
    widthProperty().addListener((_, _, width) -> arrange(width.doubleValue()));
    host.conflict().addListener(moved);
    read(host.conflict().get(), false);
  }

  private void arrange(double width) {
    boolean now = width < SIDE_BY_SIDE;
    if (now != stacked) {
      stacked = now;
      boxes.values().forEach(QuestionBox::arrange);
    }
  }

  private static Label label(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  private static void set(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  @Override
  public void requestFocus() {
    if (work == Work.MERGING) {
      // Nothing can be pressed, and no key goes to the window behind.
      super.requestFocus();
      return;
    }
    notes.stream()
        .flatMap(note -> note.questions.stream())
        .filter(box -> choices.of(box.question).isEmpty())
        .findFirst()
        .or(() -> notes.stream().flatMap(note -> note.questions.stream()).findFirst())
        .filter(_ -> work == Work.NONE)
        .ifPresentOrElse(QuestionBox::focus, later::requestFocus);
  }

  /** Whether the merge was asked for and has not ended. */
  public boolean isMerging() {
    return work == Work.MERGING;
  }

  // --- The end --------------------------------------------------------------------

  /**
   * A merge that was asked for cannot be left for later: the sheet waits for what becomes of it.
   */
  private void later() {
    if (work != Work.MERGING) {
      end();
    }
  }

  /** Closes the sheet, whatever it waits for: nothing more is done with the answer. */
  public void end() {
    if (!closed) {
      closed = true;
      host.conflict().removeListener(moved);
      reading.cancel();
      joining.cancel();
      close.run();
    }
  }

  // --- What there is to choose ----------------------------------------------------

  private void moved(Optional<NeedsChoice> now) {
    // What a merge of this sheet does to it is told by its result.
    if (work != Work.MERGING && !now.equals(latest)) {
      read(now, true);
    }
  }

  /**
   * @param anew whether the texts were shown before
   */
  private void read(Optional<NeedsChoice> now, boolean anew) {
    latest = now;
    problem = "";
    if (now.isEmpty()) {
      reading.cancel();
      work = Work.NONE;
      questions = Optional.empty();
      show(false);
      return;
    }
    noteFocus();
    work = Work.COMPARING;
    update();
    SettingsReader settings = new SettingsReader(host.preferences());
    FactWords words = new FactWords(messages, host.today());
    reading.submit(
        () -> MergeQuestions.of(now.get(), settings, messages, words),
        found -> {
          work = Work.NONE;
          questions = Optional.of(found);
          choices.keepFor(found);
          show(anew);
        },
        failure -> {
          PastWords.tell(failure);
          work = Work.NONE;
          questions = Optional.empty();
          show(false);
          problem = messages.text("conflict.unreadable");
          update();
        });
  }

  /** Whether the keyboard goes there, or will once the window is in front again. */
  private boolean hasFocus(Node part) {
    Node node = getScene() == null ? null : getScene().getFocusOwner();
    while (node != null && node != part) {
      node = node.getParent();
    }
    return node != null;
  }

  /** Before the questions are disabled, which takes the focus from them. */
  private void noteFocus() {
    boxes.values().stream()
        .filter(this::hasFocus)
        .findFirst()
        .ifPresent(box -> focused = Optional.of(box.question.key()));
  }

  private void show(boolean anew) {
    noteFocus();
    // Another sheet may have it meanwhile.
    boolean hadFocus = hasFocus(this);
    double place = scroll.getVvalue();
    boxes.clear();
    notes.clear();
    questions.ifPresent(found -> found.notes().forEach(note -> notes.add(new NoteBox(note))));
    list.getChildren().setAll(notes);
    set(
        merged,
        questions
            .filter(found -> found.merged() > 0)
            .map(found -> messages.count("conflict.merged", found.merged()))
            .orElse(""));
    set(again, anew ? messages.text("conflict.again") : "");
    later.setText(messages.text(latest.isEmpty() ? "sheet.close" : "conflict.later"));
    update();
    if (anew) {
      scroll.setVvalue(place);
    }
    if (hadFocus) {
      // Before its first pulse the pane that scrolls has no content that could have the focus.
      scroll.applyCss();
      focused.map(boxes::get).ifPresentOrElse(QuestionBox::focus, this::requestFocus);
    }
    focused = Optional.empty();
  }

  /** Shows the choices, and whether it can be merged or why not. */
  private void update() {
    boolean waits = work != Work.NONE;
    int missing = questions.map(choices::missing).orElse(0);
    notes.forEach(NoteBox::update);
    list.setDisable(waits);
    later.setDisable(work == Work.MERGING);
    merge.setDisable(waits || questions.isEmpty() || missing > 0);
    String said =
        switch (work) {
          case MERGING -> messages.text("conflict.merging");
          case COMPARING -> messages.text("conflict.comparing");
          case NONE ->
              !problem.isEmpty()
                  ? problem
                  : questions.isEmpty()
                      ? messages.text("conflict.none")
                      : missing > 0
                          ? messages.count("conflict.missing", missing)
                          : messages.text("conflict.ready");
        };
    status.setText(said);
    status.pseudoClassStateChanged(PROBLEM, !waits && !problem.isEmpty());
    merge.setAccessibleHelp(said);
  }

  private void chosen() {
    problem = "";
    update();
  }

  // --- The merge ------------------------------------------------------------------

  private void merge() {
    if (work != Work.NONE || questions.isEmpty() || choices.missing(questions.get()) > 0) {
      return;
    }
    MergeQuestions asked = questions.get();
    MergeChoices made = choices.copy();
    work = Work.MERGING;
    problem = "";
    update();
    requestFocus();
    joining.submit(
        () -> made.outcome(asked),
        outcome -> {
          switch (outcome) {
            case MergeChoices.Outcome.Files(Map<String, FileResolution> resolutions) ->
                // Nothing is received by itself while a choice waits.
                host.rehearse(now -> compared(asked, resolutions, now));
            case MergeChoices.Outcome.Refused(Map<Note, Defect> refused) -> {
              refused.forEach((note, why) -> choices.refuse(note, Optional.of(why)));
              fail(messages.text("conflict.refused"));
            }
            case MergeChoices.Outcome.Missing _ -> fail("");
          }
        },
        failure -> {
          PastWords.tell(failure);
          fail(messages.text("conflict.failed"));
        });
  }

  /** Merges if both sides are those that were shown, and else shows them as they are now. */
  private void compared(
      MergeQuestions asked, Map<String, FileResolution> resolutions, Optional<NeedsChoice> now) {
    if (closed) {
      return;
    }
    if (isOf(asked, now)) {
      host.resolve(asked.sides(), resolutions, result -> finished(asked, result));
    } else {
      read(now, true);
    }
  }

  private static boolean isOf(MergeQuestions asked, Optional<NeedsChoice> now) {
    return now.map(NeedsChoice::sides).equals(Optional.of(asked.sides()));
  }

  private void finished(MergeQuestions asked, SyncResult result) {
    if (closed) {
      return;
    }
    Optional<StepResult.Failed> failure = result.failure();
    if (failure.isEmpty() || failure.get().step() == SyncStep.PUSH) {
      // That it could not be sent is told by the window, and tried again as ever.
      end();
      return;
    }
    SyncFailure reason = failure.get().reason();
    if (reason == SyncFailure.STALE) {
      work = Work.COMPARING;
      update();
      host.rehearse(now -> rehearsed(asked, now));
      return;
    }
    if (reason == SyncFailure.CONTENT_REFUSED) {
      Set<Path> refused = new HashSet<>(result.conflictedFiles());
      asked.notes().stream()
          .filter(note -> refused.contains(note.file().file()))
          .forEach(note -> choices.refuse(note, Optional.empty()));
    }
    fail(host.explain(reason));
    moved(host.conflict().get());
  }

  private void rehearsed(MergeQuestions asked, Optional<NeedsChoice> now) {
    if (closed) {
      return;
    }
    if (isOf(asked, now)) {
      // The other side was not reached: the texts would only be those that have moved.
      reading.cancel();
      fail(messages.text("conflict.not-compared"));
    } else if (!now.equals(latest)) {
      read(now, true);
    }
  }

  private void fail(String why) {
    work = Work.NONE;
    problem = why;
    update();
    if (hasFocus(this)) {
      merge.requestFocus();
    }
  }

  // --- A note ---------------------------------------------------------------------

  private String word(Choice choice) {
    return messages.text(
        switch (choice) {
          case MINE -> "conflict.mine";
          case THEIRS -> "conflict.theirs";
          case BOTH -> "conflict.both";
        });
  }

  private static KeyCode key(Choice choice) {
    return switch (choice) {
      case MINE -> KeyCode.M;
      case THEIRS -> KeyCode.T;
      case BOTH -> KeyCode.B;
    };
  }

  private final class NoteBox extends VBox {
    private final Note note;
    private final String name;
    private final List<QuestionBox> questions = new ArrayList<>();
    private final Label refused = label("", "conflict-refused");
    private final Map<Choice, ToggleButton> whole = new EnumMap<>(Choice.class);
    private final WordFlow wholes = new WordFlow();

    NoteBox(Note note) {
      this.note = note;
      this.name = note.file().inWorkspace() ? host.name(note.file().file()) : note.file().path();
      getStyleClass().add("conflict-note");
      getChildren().add(label(name, "conflict-name"));
      String about = about();
      if (!about.isEmpty()) {
        getChildren().add(label(about, "conflict-about"));
      }
      if (note.questions().size() > 1) {
        WordFlow all = new WordFlow(all(Choice.MINE), all(Choice.THEIRS));
        all.getStyleClass().add("conflict-choices");
        getChildren().add(all);
      }
      for (Question question : note.questions()) {
        QuestionBox box = new QuestionBox(note, name, question);
        questions.add(box);
        boxes.put(question.key(), box);
      }
      getChildren().addAll(questions);
      if (note.kind() == Kind.ENTRIES) {
        for (Choice side : List.of(Choice.MINE, Choice.THEIRS)) {
          ToggleButton button = new ToggleButton(messages.text(wholeKey(side)));
          button.setMnemonicParsing(false);
          button.setOnAction(_ -> {
            choices.chooseWhole(note, side);
            chosen();
          });
          whole.put(side, button);
        }
        wholes.getChildren().addAll(whole.values());
        wholes.getStyleClass().add("conflict-choices");
        getChildren().addAll(refused, wholes);
      }
    }

    private static String wholeKey(Choice side) {
      return side == Choice.MINE ? "conflict.whole.mine" : "conflict.whole.theirs";
    }

    private String about() {
      return switch (note.kind()) {
        case ENTRIES -> "";
        case DELETION ->
            messages.text(note.isKeptByMine() ? "conflict.deleted.there" : "conflict.deleted.here");
        case WHOLE ->
            note.merge()
                .defect()
                .map(why -> messages.text("conflict.whole.defect", defect(why)))
                .orElseGet(() -> messages.text("conflict.whole.file"));
      };
    }

    private Button all(Choice side) {
      String text =
          messages.text(side == Choice.MINE ? "conflict.all.mine" : "conflict.all.theirs");
      Button button = new Button(text);
      button.setMnemonicParsing(false);
      button.setAccessibleText(messages.text("conflict.spoken.note", text, name));
      button.setOnAction(_ -> {
        choices.chooseAll(note, side);
        chosen();
      });
      return button;
    }

    void update() {
      questions.forEach(QuestionBox::update);
      if (note.kind() != Kind.ENTRIES) {
        return;
      }
      boolean offered = choices.isRefused(note);
      set(
          refused,
          offered
              ? messages.text(
                  "conflict.note-refused",
                  choices
                      .defect(note)
                      .map(ConflictSheet.this::defect)
                      .orElseGet(() -> messages.text("conflict.defect.content")))
              : "");
      wholes.setVisible(offered);
      wholes.setManaged(offered);
      Optional<Choice> taken = choices.whole(note);
      whole.forEach((side, button) ->
          select(button, taken.equals(Optional.of(side)), messages.text(wholeKey(side)), name));
    }
  }

  private String defect(Defect defect) {
    return messages.text(
        switch (defect) {
          case NOT_ENCODABLE -> "conflict.defect.not-encodable";
          case LINE_ENDINGS -> "conflict.defect.line-endings";
          case SAME_IDENTIFIER -> "conflict.defect.same-identifier";
          case STRUCTURE -> "conflict.defect.structure";
        });
  }

  /** Shows whether a button is the choice, and has it said with what the choice is about. */
  private void select(ToggleButton button, boolean selected, String word, String about) {
    button.setSelected(selected);
    button.setAccessibleText(
        messages.text(selected ? "conflict.spoken.chosen" : "conflict.spoken.note", word, about));
  }

  // --- An entry -------------------------------------------------------------------

  private final class QuestionBox extends VBox {
    private final Note note;
    private final Question question;
    private final String about;
    private final GridPane sides = new GridPane();
    private final VBox theirs;
    private final Map<Choice, ToggleButton> buttons = new EnumMap<>(Choice.class);

    QuestionBox(Note note, String name, Question question) {
      this.note = note;
      this.question = question;
      getStyleClass().add("conflict-entry");
      boolean entry = note.kind() == Kind.ENTRIES;
      String title =
          question
              .title()
              .map(one -> one.isBlank() ? messages.text("conflict.untitled") : one)
              .orElseGet(() -> messages.text("conflict.top"));
      this.about = entry ? messages.text("conflict.spoken.entry", title, name) : name;
      if (entry) {
        getChildren().add(label(title, "conflict-title"));
        if (question.place()) {
          getChildren()
              .add(
                  label(
                      messages.text(
                          question.text() ? "conflict.place-and-text" : "conflict.place-only"),
                      "conflict-about"));
        }
      }
      theirs = side(question.theirs(), "conflict.side.theirs");
      sides.getStyleClass().add("conflict-sides");
      sides.setMinWidth(0);
      sides.add(side(question.mine(), "conflict.side.mine"), 0, 0);
      sides.add(theirs, 1, 0);
      arrange();
      getChildren().add(sides);
      List<Choice> offered = new ArrayList<>();
      if (note.kind() == Kind.DELETION) {
        // What is kept comes first, whichever side has it.
        offered.add(note.isKeptByMine() ? Choice.MINE : Choice.THEIRS);
        offered.add(note.isKeptByMine() ? Choice.THEIRS : Choice.MINE);
      } else {
        question.choices().stream().sorted().forEach(offered::add);
      }
      WordFlow flow = new WordFlow();
      flow.getStyleClass().add("conflict-choices");
      for (Choice choice : offered) {
        ToggleButton button = new ToggleButton(wordOf(choice));
        button.setMnemonicParsing(false);
        button.setTooltip(
            new Tooltip(
                messages.text("history.marks.key", wordOf(choice), keyOf(choice).getName())));
        button.setOnAction(_ -> choose(choice));
        buttons.put(choice, button);
        flow.getChildren().add(button);
      }
      getChildren().add(flow);
      addEventHandler(
          KeyEvent.KEY_PRESSED,
          event -> {
            if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
              return;
            }
            buttons.forEach((choice, button) -> {
              if (event.getCode() == keyOf(choice) && !event.isConsumed()) {
                event.consume();
                button.requestFocus();
                choose(choice);
              }
            });
          });
    }

    private boolean isKept(Choice choice) {
      return (choice == Choice.MINE) == note.isKeptByMine();
    }

    private String wordOf(Choice choice) {
      return note.kind() == Kind.DELETION
          ? messages.text(isKept(choice) ? "conflict.keep" : "conflict.delete")
          : word(choice);
    }

    private KeyCode keyOf(Choice choice) {
      return note.kind() == Kind.DELETION ? isKept(choice) ? KeyCode.K : KeyCode.D : key(choice);
    }

    private void choose(Choice choice) {
      choices.choose(note, question, choice);
      chosen();
    }

    void update() {
      Optional<Choice> choice = choices.of(question);
      // What is taken in place of it is said below.
      boolean whole = note.kind() == Kind.ENTRIES && choices.whole(note).isPresent();
      buttons.forEach((one, button) ->
          select(button, !whole && choice.equals(Optional.of(one)), wordOf(one), about));
    }

    void focus() {
      choices
          .of(question)
          .map(buttons::get)
          .orElseGet(() -> buttons.values().iterator().next())
          .requestFocus();
    }

    private void arrange() {
      sides.getColumnConstraints().setAll(column(stacked ? 100 : 50));
      if (!stacked) {
        sides.getColumnConstraints().add(column(50));
      }
      GridPane.setConstraints(theirs, stacked ? 0 : 1, stacked ? 1 : 0);
    }

    private static ColumnConstraints column(double percent) {
      ColumnConstraints column = new ColumnConstraints();
      column.setPercentWidth(percent);
      column.setHalignment(HPos.LEFT);
      column.setFillWidth(true);
      column.setMinWidth(0);
      return column;
    }

    private VBox side(Version version, String key) {
      String side = messages.text(key);
      VBox box = new VBox(label(side, "conflict-side-name"));
      box.getStyleClass().add("conflict-side");
      box.setMinWidth(0);
      if (question.place()) {
        box.getChildren()
            .add(
                label(
                    version.place().isEmpty()
                        ? messages.text("conflict.place.top")
                        : messages.text("conflict.place", String.join(" › ", version.place())),
                    "conflict-about"));
      }
      switch (version.sight()) {
        case Sight.Gone _ ->
            box.getChildren()
                .add(
                    label(
                        messages.text(
                            note.kind() == Kind.ENTRIES
                                ? "conflict.gone.entry"
                                : "conflict.gone.file"),
                        "conflict-gone"));
        case Sight.NoText(int bytes) ->
            box.getChildren()
                .add(label(messages.count("conflict.no-text", bytes), "conflict-gone"));
        case Sight.Text text ->
            box.getChildren()
                .add(
                    new ComparedText(
                        text, messages, messages.text("conflict.spoken.note", side, about)));
      }
      boolean removed =
          question.mine().sight() instanceof Sight.Gone
              || question.theirs().sight() instanceof Sight.Gone;
      if (removed && version.under() > 0) {
        box.getChildren()
            .add(label(messages.count("conflict.under", version.under()), "conflict-about"));
      }
      return box;
    }
  }
}
