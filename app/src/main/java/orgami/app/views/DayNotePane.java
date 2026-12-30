package orgami.app.views;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The note of a day, for a view of this day: its first lines, and a button that opens it or creates
 * it. It is not there if the preferences want no daily notes. It stands alone: whoever has it calls
 * {@link #show} with the day and each state of the session. Used on the JavaFX Application Thread.
 */
public final class DayNotePane extends HBox {
  private static final Log LOG = Log.of(DayNotePane.class);
  private static final int LINES = 4;

  private final Messages messages;
  private final Background.Slot slot;
  private final Label title = new Label();
  private final Label text = new Label();
  private final Button open = new Button();
  private final boolean inOneLine;
  private Optional<LocalDate> day = Optional.empty();

  /**
   * @param open opens the note of a day, and creates it first if there is none
   */
  public DayNotePane(Background background, Messages messages, Consumer<LocalDate> open) {
    this(background, messages, open, false);
  }

  /**
   * Makes one that is always one line high, whatever is in the note, and that names its day: for a
   * view of several days, which must stay in its place while the user goes from day to day.
   */
  public static DayNotePane inOneLine(
      Background background, Messages messages, Consumer<LocalDate> open) {
    return new DayNotePane(background, messages, open, true);
  }

  private DayNotePane(
      Background background, Messages messages, Consumer<LocalDate> open, boolean inOneLine) {
    this.messages = messages;
    this.inOneLine = inOneLine;
    this.slot = background.slot();
    getStyleClass().add("day-note");
    title.setText(messages.text("notes.day.title"));
    title.getStyleClass().add("inspector-section");
    text.getStyleClass().add("day-note-text");
    text.setWrapText(!inOneLine);
    Pane about = inOneLine ? new HBox(title, text) : new VBox(title, text);
    if (inOneLine) {
      about.getStyleClass().add("day-note-line");
      title.setMinWidth(USE_PREF_SIZE);
      text.setMinWidth(0);
    }
    about.setMinWidth(0);
    setHgrow(about, Priority.ALWAYS);
    this.open.setMinWidth(USE_PREF_SIZE);
    this.open.setOnAction(_ -> day.ifPresent(open));
    getChildren().addAll(about, this.open);
    showNothing();
  }

  /**
   * Shows the note of a day, as it is in a state of the session.
   *
   * @param wanted nothing if no day is in sight
   */
  public void show(Optional<LocalDate> wanted, SessionState state) {
    if (wanted.isEmpty()
        || !(state.phase() instanceof Ready)
        || state.content().roots().isEmpty()
        || state.preferences().notes().daily().mode() == NotePreferences.DailyMode.OFF) {
      showNothing();
      return;
    }
    LocalDate asked = wanted.get();
    if (!wanted.equals(day)) {
      // The text of another day is not left there.
      text.setText("");
      open.setDisable(true);
    }
    day = wanted;
    String name = new DateWords(messages, state.today()).full(asked);
    if (inOneLine) {
      title.setText(messages.text("notes.day.of", name));
    }
    setVisible(true);
    setManaged(true);
    slot.submit(
        () -> lines(asked, state),
        found -> {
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
        },
        failure -> LOG.error("The note of a day was not found: {0}", LogValue.type(failure)));
  }

  private void showNothing() {
    slot.cancel();
    day = Optional.empty();
    setVisible(false);
    setManaged(false);
  }

  /** The button that opens or creates the note. */
  public Button open() {
    return open;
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
