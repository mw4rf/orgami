package orgami.app.views;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.theme.Icon;
import orgami.app.views.PeriodNotes.PeriodNote;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The note of a day, for a view of this day: its first lines, a button that opens it or creates it
 * and one that adds a line to it; then links to the notes of its week, its month and its year. What
 * the preferences do not want is not there. It stands alone: whoever has it calls {@link #show}
 * with the day and each state of the session. Used on the JavaFX Application Thread.
 */
public final class DayNotePane extends HBox {
  private static final Log LOG = Log.of(DayNotePane.class);
  private static final int LINES = 4;

  /** In one line, how much of the text is worth more than a second link, in heights of the text. */
  private static final double TEXT_ROOM = 6;

  /** In one line, the least that is shown of the text of a note. */
  private static final double LEAST_TEXT = 4;

  /**
   * What a view of the calendar has the notes of.
   *
   * @param day nothing for a view on which the user is on no day
   * @param periods the most wanted first: the others go if there is no room
   * @param within a day of these periods
   */
  public record Wanted(Optional<LocalDate> day, List<NotePeriod> periods, LocalDate within) {
    public Wanted {
      periods = List.copyOf(periods);
    }
  }

  private final Messages messages;
  private final Background.Slot slot;
  private final Label title = new Label();
  private final Label text = new Label();
  private final Button open = new Button();
  private final boolean inOneLine;
  private final Button add = new Button();
  private final Pane links;
  private final PeriodNotes periods;
  private Optional<LocalDate> day = Optional.empty();

  /** Whether the text is that of a note, and not that there is none. */
  private boolean hasLines;

  /** Whether there are links, seen or not. */
  private boolean periodic;

  /**
   * @param open opens the note of a day, and creates it first if there is none
   * @param add asks for a line to add to the note of a day
   * @param periods the notes that the links lead to
   */
  public DayNotePane(
      Background background,
      Messages messages,
      Consumer<LocalDate> open,
      Consumer<LocalDate> add,
      PeriodNotes periods) {
    this(background, messages, open, add, periods, false);
  }

  /**
   * Makes one that is always one line high, whatever is in the note, and that names its day: for a
   * view of several days, which must stay in its place while the user goes from day to day. The
   * links come after the text; {@link #show(Wanted, SessionState)} says which.
   */
  public static DayNotePane inOneLine(
      Background background,
      Messages messages,
      Consumer<LocalDate> open,
      Consumer<LocalDate> add,
      PeriodNotes periods) {
    return new DayNotePane(background, messages, open, add, periods, true);
  }

  private DayNotePane(
      Background background,
      Messages messages,
      Consumer<LocalDate> open,
      Consumer<LocalDate> add,
      PeriodNotes periods,
      boolean inOneLine) {
    this.periods = periods;
    this.messages = messages;
    this.inOneLine = inOneLine;
    this.slot = background.slot();
    getStyleClass().add("day-note");
    title.setText(messages.text("notes.day.title"));
    title.getStyleClass().add("inspector-section");
    text.getStyleClass().add("day-note-text");
    links = inOneLine ? new HBox() : new FlowPane();
    links.getStyleClass().add("day-note-links");
    text.setWrapText(!inOneLine);
    Pane about = inOneLine ? new HBox(title, text) : new VBox(title, text, links);
    if (inOneLine) {
      about.getStyleClass().add("day-note-line");
      title.setMinWidth(USE_PREF_SIZE);
      text.setMinWidth(0);
      setMinWidth(0);
    }
    about.setMinWidth(0);
    setHgrow(about, Priority.ALWAYS);
    this.open.setMinWidth(USE_PREF_SIZE);
    this.open.setOnAction(_ -> day.ifPresent(open));
    if (inOneLine) {
      this.add.setGraphic(Icon.ADD.node());
      this.add.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and would make the line higher than it is.
      this.add.setMinHeight(USE_PREF_SIZE);
    } else {
      this.add.setText(messages.text("notes.day.add"));
    }
    this.add.setMinWidth(USE_PREF_SIZE);
    this.add.setOnAction(_ -> day.ifPresent(add));
    getChildren().addAll(about, this.add, this.open);
    if (inOneLine) {
      links.setMinWidth(USE_PREF_SIZE);
      getChildren().add(1, links);
      widthProperty().subscribe(this::fit);
    }
    showNothing();
  }

  /**
   * Shows the note of a day and those of its periods, as they are in a state of the session.
   *
   * @param wanted nothing if no day is in sight
   */
  public void show(Optional<LocalDate> wanted, SessionState state) {
    if (wanted.isEmpty()) {
      showNothing();
    } else {
      show(new Wanted(wanted, List.of(NotePeriod.values()), wanted.get()), state);
    }
  }

  /** Shows the notes that a view has, as they are in a state of the session. */
  public void show(Wanted wanted, SessionState state) {
    NotePreferences notes = state.preferences().notes();
    boolean daily =
        wanted.day().isPresent() && notes.daily().mode() != NotePreferences.DailyMode.OFF;
    periodic =
        wanted.periods().stream()
            .anyMatch(period -> notes.of(period).mode() != NotePreferences.PeriodMode.OFF);
    if (!(state.phase() instanceof Ready)
        || state.content().roots().isEmpty()
        || !(daily || periodic)) {
      showNothing();
      return;
    }
    // In one line, a link alone would not say what it is.
    setShown(title, daily || inOneLine);
    if (inOneLine) {
      setHgrow(getChildren().getFirst(), daily ? Priority.ALWAYS : Priority.NEVER);
    }
    List.of(text, open, add).forEach(node -> setShown(node, daily));
    setShown(links, periodic);
    LocalDate asked = wanted.day().orElse(wanted.within());
    if (!Optional.of(asked).equals(day)) {
      // The text of another day is not left there.
      text.setText("");
      open.setDisable(true);
      if (!inOneLine) {
        // In one line they say themselves what they open, and most often stay the same.
        links.getChildren().clear();
      }
    }
    day = Optional.of(asked);
    String name = new DateWords(messages, state.today()).full(asked);
    if (inOneLine) {
      title.setText(
          daily ? messages.text("notes.day.of", name) : messages.text("notes.period.title"));
    }
    String adds = messages.text("notes.day.add.of", name);
    if (inOneLine) {
      add.setAccessibleText(adds);
      add.setTooltip(new Tooltip(adds));
    } else {
      // Its name is the text that it shows.
      add.setAccessibleHelp(adds);
    }
    setVisible(true);
    setManaged(true);
    slot.submit(
        () ->
            new Found(
                daily ? lines(asked, state) : Optional.empty(),
                periods.of(wanted.periods(), wanted.within(), state).toList()),
        all -> {
          show(all.periods());
          Optional<List<String>> found = all.day();
          hasLines = found.filter(lines -> !lines.isEmpty()).isPresent();
          text.setText(
              found
                  .map(lines ->
                      lines.isEmpty()
                          ? messages.text(inOneLine ? "notes.day.empty.short" : "notes.day.empty")
                          : String.join(inOneLine ? "  " : "\n", lines))
                  .orElseGet(
                      () -> messages.text(inOneLine ? "notes.day.none.short" : "notes.day.none")));
          open.setText(messages.text(found.isPresent() ? "notes.day.open" : "notes.day.create"));
          open.setAccessibleText(
              messages.text(found.isPresent() ? "notes.day.open.of" : "notes.day.create.of", name));
          open.setDisable(false);
          fit();
        },
        failure -> LOG.error("The note of a day was not found: {0}", LogValue.type(failure)));
  }

  private record Found(Optional<List<String>> day, List<PeriodNote> periods) {
    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Found[periods=" + periods.size() + "]";
    }
  }

  /** The links that are there stay, so that the focus does too. */
  private void show(List<PeriodNote> found) {
    while (links.getChildren().size() > found.size()) {
      links.getChildren().removeLast();
    }
    while (links.getChildren().size() < found.size()) {
      links.getChildren().add(new Hyperlink());
    }
    for (int i = 0; i < found.size(); i++) {
      PeriodNote note = found.get(i);
      Hyperlink link = (Hyperlink) links.getChildren().get(i);
      link.setText(note.title());
      link.setVisited(false);
      String said =
          messages.text(note.exists() ? "notes.period.open" : "notes.period.create", note.title());
      link.setAccessibleText(said);
      if (inOneLine) {
        link.setTooltip(new Tooltip(said));
      }
      link.setOnAction(_ -> {
        link.setVisited(false);
        note.open().run();
      });
    }
  }

  /**
   * In one line, leaves out what has no room: all links but the first, then the text, then the
   * first link too. A few letters of a note say nothing, and the button says that there is none.
   */
  private void fit() {
    if (!inOneLine || day.isEmpty() || getWidth() == 0) {
      return;
    }
    List<Node> others = links.getChildren().stream().skip(1).toList();
    setShown(links, periodic);
    others.forEach(link -> setShown(link, true));
    setShown(text, open.isManaged());
    applyCss();
    double wanted = text.isManaged() ? text.prefWidth(-1) : 0;
    double em = text.getFont().getSize();
    boolean room = getWidth() >= prefWidth(-1) - wanted + Math.min(wanted, TEXT_ROOM * em);
    others.forEach(link -> setShown(link, room));
    double left = getWidth() - (prefWidth(-1) - wanted);
    setShown(
        text, text.isManaged() && left >= (hasLines ? Math.min(wanted, LEAST_TEXT * em) : wanted));
    // The day is worth more than the note of its week, which the page of the day has too.
    setShown(
        links, periodic && (!open.isManaged() || text.isManaged() || getWidth() >= prefWidth(-1)));
    // The text gives way before the title does.
    title.setMinWidth(text.isManaged() ? USE_PREF_SIZE : 0);
  }

  private static void setShown(Node node, boolean shown) {
    node.setVisible(shown);
    node.setManaged(shown);
  }

  private void showNothing() {
    slot.cancel();
    day = Optional.empty();
    setShown(this, false);
  }

  /** The button that opens or creates the note. */
  public Button open() {
    return open;
  }

  /** The button that adds a line to the note. */
  public Button add() {
    return add;
  }

  /** The links to the notes of the week, the month and the year, those that are shown. */
  public List<Hyperlink> links() {
    return links.getChildren().stream().filter(Node::isVisible).map(Hyperlink.class::cast).toList();
  }

  /** What is said of the note. */
  public String text() {
    return text.getText();
  }

  /** Returns the first lines of a note, or nothing if there is no note. */
  private static Optional<List<String>> lines(LocalDate day, SessionState state) {
    // Nothing is made of this plan, so its identifier is never seen.
    DailyNote note =
        new NoteWriter(state.preferences(), () -> "none")
            .daily(state.content().index(), state.content().roots(), day)
            .orElseThrow();
    return switch (note) {
      case DailyNote.InFile(Path file) -> state.content().outline(file).map(DayNotePane::lines);
      case DailyNote.AtHeading(EntryInfo entry) ->
          Optional.of(lines(entry.file().document().source(), afterHeadline(entry)));
      case DailyNote.Missing _, DailyNote.Refused _ -> Optional.empty();
    };
  }

  private static List<String> lines(FileOutline file) {
    SourceText source = file.file().document().source();
    return lines(source, new Span(0, source.length()));
  }

  private static Span afterHeadline(EntryInfo entry) {
    return new Span(entry.entry().headline().span().end(), entry.entry().span().end());
  }

  /** Leaves out keywords and drawers, which say nothing of the day. */
  private static List<String> lines(SourceText source, Span span) {
    List<String> found = new ArrayList<>();
    boolean drawer = false;
    for (String line : (Iterable<String>) source.text(span).lines()::iterator) {
      String text = line.strip();
      if (drawer) {
        drawer = !text.toUpperCase(Locale.ROOT).equals(":END:");
      } else if (text.matches(":[\\w-]+:")) {
        drawer = true;
      } else if (!text.isEmpty() && !text.startsWith("#+")) {
        found.add(text);
        if (found.size() == LINES) {
          break;
        }
      }
    }
    return found;
  }
}
