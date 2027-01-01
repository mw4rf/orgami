package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.util.Duration;
import orgami.app.controls.ChoiceButton;
import orgami.app.editor.EditorControl;
import orgami.app.editor.LineMarks;
import orgami.app.editor.LineMarks.Removed;
import orgami.app.history.SinceSource.Found;
import orgami.app.i18n.Messages;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.git.TextContent;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * What changed, marked in the note: in the text of a version what it added, what it removed and the
 * labels of its entries; in the text of today, on request, the margin and the labels only. Used on
 * the JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>The marks are display only: neither text is changed, and what was removed is in memory
 *       only.
 *   <li>Everything is found in the background. A key typed in the text of today only starts a wait;
 *       until the new marks are there, the old ones go with their lines.
 *   <li>Marks are shown only for the text that they were made for.
 * </ul>
 */
public final class ChangeMarks {
  /** What the changes of the text of today are counted from. */
  public sealed interface Since {
    /** The last time that the note was exchanged with another machine. */
    record LastExchange() implements Since {}

    /** The start of the day before today. */
    record Yesterday() implements Since {}

    /** The start of a day. */
    record Day(LocalDate day) implements Since {}
  }

  /** What the window does for it. */
  public interface Host {
    /** What the last exchange brought, as far as it is known. */
    Optional<Received.Range> received();

    /**
     * Finds what the note was at the last exchange; empty if there was none. Not for the JavaFX
     * thread.
     *
     * @param last what {@link #received} gave
     */
    Optional<Found> lastExchange(Path note, Optional<Received.Range> last) throws GitException;

    /** Asks for a day beside a node; does nothing more if the user gives up. */
    void askDay(Node beside, Consumer<LocalDate> then);
  }

  /** How long nothing is typed before the marks are found again. */
  static final Duration QUIET = Duration.millis(300);

  /** The places of these nodes among those that others add to the bar. */
  private static final int IN_BAR = 10;

  /** What the text of today is compared with, once it is known. */
  private record Start(OrgFile file, String words) {}

  private final PastView past;
  private final OrgEditor today;
  private final Messages messages;
  private final Clock clock;
  private final VersionSource.Finder finder;
  private final Host host;

  private final Background.Slot pastMarks;
  private final Background.Slot starts;
  private final Background.Slot todayMarks;
  private final PauseTransition quiet = new PauseTransition(QUIET);

  private final BooleanProperty shown = new SimpleBooleanProperty(this, "shown", true);
  private final BooleanProperty folded = new SimpleBooleanProperty(this, "folded");

  /** Whether the text in sight has a change to go to. */
  private final ReadOnlyBooleanWrapper steps = new ReadOnlyBooleanWrapper(this, "steps");

  private final ReadOnlyBooleanWrapper pastSteps = new ReadOnlyBooleanWrapper(this, "pastSteps");

  /** The marks of the version shown, whether or not they are in sight. */
  private LineMarks ofPast = LineMarks.NONE;

  /** The changes that these are the marks of. */
  private Optional<NoteChanges> changes = Optional.empty();

  private Runnable onPastMarks = () -> {};

  /** The folds of Org that are open while what did not change is hidden. */
  private final Map<Integer, Integer> opened = new HashMap<>();

  private final Label position = new Label();
  private final ChoiceButton compared;
  private final Button toggle;
  private final Button fold;

  private final SinceBar sinceBar;

  /** The note that the changes of today are shown for; empty while they are not. */
  private Optional<Path> note = Optional.empty();

  private Optional<Since> since = Optional.empty();
  private Optional<Start> start = Optional.empty();

  /** Whether nothing was found yet for the choice that was made. */
  private boolean first;

  /**
   * @param today the editor whose place the past takes
   * @param finder as that of the past
   */
  public ChangeMarks(
      PastView past,
      OrgEditor today,
      VersionSource.Finder finder,
      Background background,
      Messages messages,
      Clock clock,
      Host host) {
    this.past = past;
    this.today = today;
    this.finder = finder;
    this.messages = messages;
    this.clock = clock;
    this.host = host;
    pastMarks = background.slot();
    starts = background.slot();
    todayMarks = background.slot();

    compared = new ChoiceButton(messages.text("history.marks.compared"));
    compared.setTooltip(new Tooltip(messages.text("history.marks.compared")));
    compared.setMinWidth(ChoiceButton.USE_PREF_SIZE);
    compared.visibleProperty().bind(past.pastProperty());
    compared.managedProperty().bind(past.pastProperty());
    past.addNode(IN_BAR, compared);
    position.getStyleClass().add("time-place");
    position.setMinWidth(Label.USE_PREF_SIZE);
    position.visibleProperty().bind(past.pastProperty().and(position.textProperty().isNotEmpty()));
    position.managedProperty().bind(position.visibleProperty());
    past.addNode(IN_BAR + 1, position);
    ObservableBooleanValue canStep = past.pastProperty().and(pastSteps);
    arrow(KeyCode.P, IN_BAR + 2, "history.marks.previous", Icon.BACK, () -> step(-1));
    arrow(KeyCode.N, IN_BAR + 3, "history.marks.next", Icon.FORWARD, () -> step(1));
    toggle =
        letter(
            KeyCode.C,
            IN_BAR + 4,
            "history.marks.hide",
            past.pastProperty(),
            () -> shown.set(!shown.get()));
    fold =
        letter(
            KeyCode.F, IN_BAR + 5, "history.marks.fold", canStep, () -> folded.set(!folded.get()));
    past.bar().onLetter(KeyCode.O, () -> past.reader().control().openRemovedAtCaret());
    shown.addListener((_, _, _) -> {
      name(toggle, shown.get() ? "history.marks.hide" : "history.marks.show", "C");
      showPast();
    });
    folded.addListener((_, _, _) -> {
      name(fold, folded.get() ? "history.marks.unfold" : "history.marks.fold", "F");
      foldPast();
    });
    past.comparisonProperty().addListener((_, _, now) -> compare(now));
    past.againstProperty().addListener((_, _, _) -> showCompared());
    past.shownProperty()
        .addListener((_, _, _) -> {
          showCompared();
          tellSteps();
        });
    showCompared();

    sinceBar =
        new SinceBar(
            messages,
            new SinceBar.Owner() {
              @Override
              public void choose(Since wanted) {
                ChangeMarks.this.since(wanted);
              }

              @Override
              public void askDay(Node beside) {
                host.askDay(beside, day -> ChangeMarks.this.since(new Since.Day(day)));
              }

              @Override
              public void step(int by) {
                ChangeMarks.this.step(by);
              }

              @Override
              public void close() {
                ChangeMarks.this.closeSince(true);
              }
            });
    quiet.setOnFinished(_ -> markToday());
    today.setOnText(this::textChanged);
  }

  /** Adds a button to the bar that a letter presses too, while the keyboard is in the bar. */
  private Button letter(
      KeyCode letter, int order, String key, ObservableBooleanValue available, Runnable action) {
    Button button = past.addAction(order, messages.text(key), action, available);
    button.managedProperty().bind(past.pastProperty());
    name(button, key, letter.getName());
    past.bar().onLetter(letter, button::fire);
    return button;
  }

  /** The same with an icon, which has its place in the narrowest bar. */
  private void arrow(KeyCode letter, int order, String key, Icon icon, Runnable action) {
    Button button = SinceBar.icon(messages.text(key), icon, action);
    button
        .getTooltip()
        .setText(messages.text("history.marks.key", messages.text(key), letter.getName()));
    button.disableProperty().bind(pastSteps.not());
    button.visibleProperty().bind(past.pastProperty());
    button.managedProperty().bind(past.pastProperty());
    past.addNode(order, button);
    past.bar().onLetter(letter, button::fire);
  }

  private void name(Button button, String key, String letter) {
    String text = messages.text(key);
    button.setText(text);
    button.setTooltip(new Tooltip(messages.text("history.marks.key", text, letter)));
  }

  // --- For others --------------------------------------------------------------

  /** Whether the changes of a version are marked in its text; they are at first. */
  public BooleanProperty shownProperty() {
    return shown;
  }

  /** Whether the long stretches without change of a version are hidden. */
  public BooleanProperty foldedProperty() {
    return folded;
  }

  /** Whether {@link #step} has somewhere to go in the text in sight. */
  public ReadOnlyBooleanProperty stepsProperty() {
    return steps.getReadOnlyProperty();
  }

  /** Sets what runs when {@link #removedAt} may have another answer for the same place. */
  void setOnPastMarks(Runnable action) {
    onPastMarks = action;
  }

  /** What changed in the version that is shown, while it is known. */
  public Optional<NoteChanges> changes() {
    return changes;
  }

  /**
   * The removed passages of {@link #changes} that a display line of the version stands for: what
   * can be taken back from there. Several are what was removed from one place.
   *
   * @param inScene the pointer; empty for the row of the caret
   * @return none if there is no removed text there, or if the changes are not shown
   */
  public List<NoteChanges.Removed> removedAt(Optional<Point2D> inScene) {
    if (changes.isEmpty() || !past.pastProperty().get()) {
      return List.of();
    }
    EditorControl control = past.reader().control();
    List<Removed> found =
        inScene
            .map(point -> {
              Point2D here = control.sceneToLocal(point);
              return control.removedAt(here.getX(), here.getY()).stream().toList();
            })
            .orElseGet(control::removedAtCaret);
    List<NoteChanges.Removed> all = changes.get().removed();
    return found.stream().flatMap(one -> one.passages().stream()).map(all::get).toList();
  }

  // --- The past ----------------------------------------------------------------

  private FactWords words() {
    return new FactWords(messages, past.host().state().today());
  }

  private void compare(Optional<Comparison> found) {
    pastMarks.cancel();
    changes = Optional.empty();
    ofPast = LineMarks.NONE;
    // Those of a text that is no longer there.
    opened.clear();
    showPast();
    Optional<Passage> passage = past.reader().passage();
    if (found.isEmpty() || passage.isEmpty()) {
      return;
    }
    Comparison comparison = found.get();
    Passage open = passage.get();
    MarkBuilder.Part part = new MarkBuilder.Part(open.offsetInFile(0), open.text().length());
    FactWords words = words();
    VersionLoader.submit(
        pastMarks,
        () ->
            MarkBuilder.of(
                comparison.earlier(),
                comparison.later(),
                comparison.changes(),
                part,
                messages,
                words),
        marks -> {
          if (past.reader().passage().equals(Optional.of(open))) {
            changes = Optional.of(comparison.changes());
            ofPast = marks;
            showPast();
          }
        },
        () -> {});
  }

  private void showPast() {
    EditorControl control = past.reader().control();
    unfoldPast(control);
    control.setMarks(shown.get() ? ofPast : LineMarks.NONE);
    foldPast();
    position.setText("");
    tellSteps();
  }

  /** Hides what did not change, or shows it again with the folds that were there. */
  private void foldPast() {
    EditorControl control = past.reader().control();
    LineMarks marks = control.marks();
    unfoldPast(control);
    if (!folded.get() || marks.isEmpty()) {
      return;
    }
    NavigableMap<Integer, Integer> stretches =
        MarkBuilder.unchanged(marks, control.document().lineCount());
    for (int header : control.document().foldHeaders()) {
      OptionalInt last = control.document().foldOf(header);
      if (stretches.containsKey(header) || hasChange(marks, header + 1, last.orElse(header))) {
        opened.put(header, last.orElseThrow());
        control.unfold(header);
      }
    }
    control.foldUnchanged(stretches, lines -> messages.count("history.marks.unchanged", lines));
  }

  private void unfoldPast(EditorControl control) {
    control.unfoldUnchanged();
    opened.forEach((header, last) -> {
      if (last < control.document().lineCount() && control.document().foldOf(header).isEmpty()) {
        control.fold(header, last);
      }
    });
    opened.clear();
  }

  private static boolean hasChange(LineMarks marks, int from, int to) {
    for (int line = from; line <= to; line++) {
      if (marks.at(line).isChange()) {
        return true;
      }
    }
    return false;
  }

  private void showCompared() {
    Against against = past.againstProperty().get();
    List<ChoiceButton.Choice> choices = new ArrayList<>();
    choices.add(choice("history.marks.compared.before", against, new Against.Before()));
    choices.add(choice("history.marks.compared.now", against, new Against.Now()));
    String value =
        switch (against) {
          case Against.Before _ -> messages.text("history.marks.compared.before");
          case Against.Now _ -> messages.text("history.marks.compared.now");
          case Against.Given(VersionId id) -> {
            String name = nameOf(id);
            choices.add(new ChoiceButton.Choice(name, true, () -> {}));
            yield name;
          }
        };
    compared.show(value, choices);
  }

  private ChoiceButton.Choice choice(String key, Against current, Against wanted) {
    return new ChoiceButton.Choice(
        messages.text(key), current.equals(wanted), () -> past.setAgainst(wanted));
  }

  private String nameOf(VersionId id) {
    return past.versions().stream()
        .filter(version -> version.id().equals(id))
        .findFirst()
        .map(version -> versionWords().when(version))
        .orElseGet(() -> messages.text("history.marks.compared.other"));
  }

  private VersionWords versionWords() {
    return new VersionWords(messages, past.host().state().today(), clock.getZone());
  }

  // --- From one change to another ----------------------------------------------

  private void tellSteps() {
    onPastMarks.run();
    pastSteps.set(!past.reader().control().marks().changes().isEmpty());
    steps.set(
        past.pastProperty().get()
            ? pastSteps.get()
            : note.isPresent() && !today.control().marks().changes().isEmpty());
  }

  /**
   * Goes to the next change of the text in sight, or to the one before if it is negative: from the
   * caret, and from one end to the other, which is said.
   */
  public void step(int by) {
    boolean inPast = past.pastProperty().get();
    EditorControl control = (inPast ? past.reader() : today).control();
    List<Integer> places = control.marks().changes();
    if (places.isEmpty()) {
      return;
    }
    int caret = control.selection().caret().line();
    int index = -1;
    for (int i = 0; i < places.size(); i++) {
      int at = places.get(i);
      if (by > 0 && index < 0 && at > caret || by < 0 && at < caret) {
        index = i;
      }
    }
    boolean around = index < 0;
    if (around) {
      index = by > 0 ? 0 : places.size() - 1;
    }
    control.goToChange(places.get(index));
    String said =
        messages.text(
            !around
                ? "history.marks.place"
                : by > 0 ? "history.marks.place.first" : "history.marks.place.last",
            index + 1,
            places.size());
    if (inPast) {
      position.setText(said);
    } else {
      sinceBar.showPlace(said);
    }
  }

  // --- The present -------------------------------------------------------------

  /**
   * Shows the bar over the text of a note as it is now that asks since when; the note is opened if
   * the editor has another one.
   */
  public void showSince(Path file) {
    if (today.passage().filter(open -> open.path().equals(file)).isEmpty()) {
      past.host().edit(file, () -> showSince(file));
      return;
    }
    past.backToNow();
    if (note.isEmpty()) {
      note = Optional.of(file);
      past.setAboveToday(sinceBar);
      sinceBar.show(Optional.empty(), "", "", false);
    }
    sinceBar.focus();
  }

  /** Shows that bar, with what changed since a time marked at once. */
  public void showSince(Path file, Since wanted) {
    if (today.passage().filter(open -> open.path().equals(file)).isEmpty()) {
      past.host().edit(file, () -> showSince(file, wanted));
      return;
    }
    showSince(file);
    since(wanted);
  }

  /** Whether the bar for the changes of today is there. */
  public boolean isSinceShown() {
    return note.isPresent();
  }

  /** Marks what changed in the note that is open since a time; {@link #showSince} comes first. */
  public void since(Since wanted) {
    if (note.isEmpty()) {
      return;
    }
    since = Optional.of(wanted);
    start = Optional.empty();
    first = true;
    todayMarks.cancel();
    today.control().setMarks(LineMarks.NONE);
    tellSteps();
    sinceBar.show(since, messages.text("history.since.looking"), "", false);
    find();
  }

  /** Looks for the last exchange again, as there may have been another one. */
  public void refresh() {
    if (since.filter(Since.LastExchange.class::isInstance).isPresent()) {
      find();
    }
  }

  private void find() {
    Path file = note.orElseThrow();
    Since wanted = since.orElseThrow();
    SessionState state = past.host().state();
    HistoryPreferences history = state.preferences().history();
    SettingsReader settings = new SettingsReader(state.preferences());
    LocalDate day =
        switch (wanted) {
          case Since.LastExchange _ -> state.today();
          case Since.Yesterday _ -> state.today().minusDays(1);
          case Since.Day(LocalDate one) -> one;
        };
    Optional<Received.Range> last = host.received();
    Instant instant = day.atStartOfDay(clock.getZone()).toInstant();
    VersionLoader.submit(
        starts,
        () -> {
          Optional<Found> found =
              wanted instanceof Since.LastExchange
                  ? host.lastExchange(file, last)
                  : SinceSource.before(file, instant, finder, history);
          return found.map(one ->
              one.content() instanceof TextContent.Found(SourceText text)
                  ? new Answer(
                      Optional.of(new Start(settings.read(file, text), named(one))),
                      Optional.empty())
                  : new Answer(
                      Optional.empty(),
                      Optional.of(
                          one.content() instanceof TextContent.Absent
                              ? "history.since.absent"
                              : "history.since.unreadable")));
        },
        answer -> {
          start = answer.flatMap(Answer::start);
          if (start.isPresent()) {
            markToday();
            return;
          }
          fail(
              answer
                  .flatMap(Answer::problem)
                  .orElse(
                      wanted instanceof Since.LastExchange
                          ? "history.since.never"
                          : "history.since.no-version"));
        },
        () -> fail("history.failed"));
  }

  /** What was found of the time that was asked for, or the key of what is said instead. */
  private record Answer(Optional<Start> start, Optional<String> problem) {}

  private String named(Found found) {
    if (found.version().isEmpty()) {
      return messages.text(
          found.received() ? "history.since.exchange.received" : "history.since.exchange.what");
    }
    Version version = found.version().get();
    return messages.text(
        found.oldest() ? "history.since.oldest" : "history.since.version",
        versionWords().date(version));
  }

  private void fail(String key) {
    start = Optional.empty();
    today.control().setMarks(LineMarks.NONE);
    tellSteps();
    sinceBar.show(since, messages.text(key), "", false);
  }

  /** Within the key that is typed. */
  private void textChanged() {
    if (note.isEmpty()) {
      return;
    }
    if (today.passage().filter(open -> open.path().equals(note.get())).isEmpty()) {
      closeSince(false);
      return;
    }
    if (start.isPresent()) {
      quiet.playFromStart();
    }
  }

  private void markToday() {
    Optional<Passage> open = today.passage();
    if (open.isEmpty() || start.isEmpty()) {
      return;
    }
    Passage passage = open.get();
    Start from = start.get();
    EditorControl control = today.control();
    long revision = control.document().revision();
    String text = today.text();
    Preferences preferences = past.host().state().preferences();
    FactWords words = words();
    VersionLoader.submit(
        todayMarks,
        () -> {
          Comparison comparison = Comparison.between(from.file(), passage.with(text, preferences));
          MarkBuilder.Part part = new MarkBuilder.Part(passage.startWith(text), text.length());
          return MarkBuilder.of(
                  comparison.earlier(),
                  comparison.later(),
                  comparison.changes(),
                  part,
                  messages,
                  words)
              .beside();
        },
        marks -> {
          // What was typed since has started another wait.
          if (control.document().revision() != revision
              || !today.passage().equals(Optional.of(passage))) {
            return;
          }
          control.setMarks(marks);
          int count = marks.changes().size();
          sinceBar.show(
              since,
              count == 0
                  ? messages.text("history.since.none")
                  : messages.count("history.marks.count", count),
              from.words(),
              count > 0);
          tellSteps();
          if (first) {
            first = false;
            sinceBar.focusResult();
          }
        },
        () -> fail("history.failed"));
  }

  private void closeSince(boolean focus) {
    boolean had = sinceBar.isFocusWithin();
    quiet.stop();
    starts.cancel();
    todayMarks.cancel();
    note = Optional.empty();
    since = Optional.empty();
    start = Optional.empty();
    today.control().setMarks(LineMarks.NONE);
    past.removeAboveToday(sinceBar);
    tellSteps();
    if (focus && had) {
      today.requestFocus();
    }
  }

  SinceBar sinceBar() {
    return sinceBar;
  }

  /** What the bar of the past says of the change that was gone to, for the tests. */
  String place() {
    return position.getText();
  }

  /** Ends what runs in the background. */
  public void forget() {
    pastMarks.cancel();
    if (note.isPresent()) {
      closeSince(false);
    }
  }
}
