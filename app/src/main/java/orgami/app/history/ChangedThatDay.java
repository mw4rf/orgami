package orgami.app.history;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.preferences.JournalPreferences.Linked;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The part Changed that day, under the note of a day: the notes that the commits of the day changed
 * and the entries that they have as done (plan/UI.md §15). Used on the JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>Nothing is read unless {@code ui.journal.linked} lists {@code changes}.
 *   <li>One day is read at a time: a day that is not in sight any more ends its reading, and the
 *       next one waits for that end.
 *   <li>The part is visible only while it has a line. A folder without a repository, a machine
 *       without git and a repository that gives no answer are not spoken of here.
 * </ul>
 */
public final class ChangedThatDay extends VBox {
  private static final Log LOG = Log.of(ChangedThatDay.class);

  /** What is in sight. */
  private record Asked(LocalDate day, SessionState state) {
    @Override
    public String toString() {
      return "Asked[" + day + "]";
    }
  }

  private final Messages messages;
  private final Supplier<Optional<HistoryAccess>> access;
  private final Clock clock;
  private final BiConsumer<LocalDate, ChangedDay.Line> open;
  private final Background.Slot slot;
  private final VBox rows = new VBox();

  private Optional<Asked> asked = Optional.empty();

  /** What the lines are made of; that of another day until the one in sight is read. */
  private Optional<DayReading.Found> found = Optional.empty();

  private ChangedDay shown = ChangedDay.NONE;

  /** The one that runs; null if none does. */
  private DayReading reading;

  /** Whether there may be more than {@link #found} once the reading that runs is over. */
  private boolean again;

  /**
   * @param access what the repositories are read with; nothing as long as no folder is open
   * @param open goes to the version of a line of a day
   */
  public ChangedThatDay(
      Background background,
      Messages messages,
      Supplier<Optional<HistoryAccess>> access,
      Clock clock,
      BiConsumer<LocalDate, ChangedDay.Line> open) {
    this.messages = messages;
    this.access = access;
    this.clock = clock;
    this.open = open;
    this.slot = background.slot();
    getStyleClass().add("changed-day");
    Label title = new Label(messages.text("changed-day.title"));
    title.getStyleClass().add("page-links-title");
    title.setWrapText(true);
    rows.getStyleClass().add("changed-day-rows");
    getChildren().addAll(title, rows);
    setInSight(false);
  }

  private void setInSight(boolean value) {
    setVisible(value);
    setManaged(value);
  }

  // --- What is in sight ----------------------------------------------------------

  /**
   * Shows what was changed on a day. The files of the state may have changed since the last one.
   */
  public void show(LocalDate day, SessionState state) {
    if (!state.preferences().ui().journal().linked().contains(Linked.CHANGES)) {
      showNothing();
      found = Optional.empty();
      return;
    }
    Optional<Asked> before = asked;
    asked = Optional.of(new Asked(day, state));
    if (before.filter(one -> one.day().equals(day)).isEmpty()) {
      if (found.filter(one -> one.day().equals(day)).isPresent()) {
        showLines();
      } else {
        clear();
      }
    } else if (isSame(before.get().state(), state)) {
      return;
    }
    lookAgain();
  }

  private static boolean isSame(SessionState one, SessionState other) {
    return one.content() == other.content()
        && one.today().equals(other.today())
        && one.preferences().equals(other.preferences());
  }

  /** No day is in sight: what is read for one is given up. */
  public void showNothing() {
    asked = Optional.empty();
    again = false;
    if (reading != null) {
      reading.close();
    }
    clear();
  }

  /** Looks for commits that were made since, if a day is in sight. */
  public void lookAgain() {
    if (asked.isEmpty()) {
      return;
    }
    if (reading == null) {
      read(asked.get());
      return;
    }
    again = true;
    if (!reading.day().equals(asked.get().day())) {
      reading.close();
    }
  }

  private void read(Asked wanted) {
    again = false;
    Optional<HistoryAccess> with = access.get();
    if (with.isEmpty()) {
      return;
    }
    DayReading one = new DayReading(wanted.day(), clock.getZone(), wanted.state(), with.get());
    reading = one;
    Optional<DayReading.Found> known = found;
    slot.submit(
        () -> one.read(known),
        result -> {
          if (isInSight(one)) {
            found = Optional.of(result);
            showLines();
          }
          over();
        },
        failure -> {
          if (isInSight(one)) {
            tell(failure);
          }
          over();
        });
  }

  private boolean isInSight(DayReading one) {
    return asked.filter(now -> now.day().equals(one.day())).isPresent();
  }

  private void over() {
    reading = null;
    if (again) {
      lookAgain();
    }
  }

  private static void tell(Throwable failure) {
    // The message of another exception may hold a path.
    if (failure instanceof GitException git) {
      if (git.kind() == GitException.Kind.INTERRUPTED) {
        // It was given up, and another one follows.
        return;
      }
      LOG.warning("The changes of a day could not be read: {0}", LogValue.code(git.kind()));
    } else {
      LOG.error("The changes of a day could not be read: {0}", LogValue.type(failure));
    }
  }

  /** Whether what is in sight is all that there is to show. */
  public boolean isReady() {
    return reading == null;
  }

  // --- The lines -------------------------------------------------------------------

  private void clear() {
    shown = ChangedDay.NONE;
    rows.getChildren().clear();
    setInSight(false);
  }

  private void showLines() {
    SessionState state = asked.orElseThrow().state();
    ChangedDay now =
        ChangedDay.of(
            found.orElseThrow(),
            state,
            messages,
            new VersionWords(messages, state.today(), clock.getZone()));
    // Lines that stay keep the keyboard.
    if (!now.equals(shown)) {
      int focused =
          lines().stream()
              .filter(Node::isFocused)
              .findFirst()
              .map(link -> lines().indexOf(link))
              .orElse(-1);
      shown = now;
      List<Node> all = new ArrayList<>();
      add(all, now.notes(), "page-link-sign", now.moreNotes());
      add(all, now.done(), "changed-day-done", now.moreDone());
      rows.getChildren().setAll(all);
      List<Hyperlink> links = lines();
      if (focused >= 0 && !links.isEmpty()) {
        links.get(Math.min(focused, links.size() - 1)).requestFocus();
      }
    }
    setInSight(!now.isEmpty());
  }

  private void add(List<Node> all, List<ChangedDay.Line> lines, String sign, int others) {
    lines.forEach(line -> all.add(row(line, sign)));
    if (others > 0) {
      Label more = new Label(messages.count("backlinks.more", others));
      more.getStyleClass().add("page-links-more");
      all.add(more);
    }
  }

  private Node row(ChangedDay.Line line, String sign) {
    Region mark = new Region();
    mark.getStyleClass().add(sign);
    Hyperlink link = new Hyperlink(line.name(), mark);
    link.getStyleClass().add("page-link");
    link.setMinWidth(0);
    link.setWrapText(true);
    link.setAccessibleRole(AccessibleRole.HYPERLINK);
    link.setAccessibleText(line.spoken());
    link.setTooltip(new Tooltip(line.place()));
    link.setOnAction(_ -> follow(link, line));
    link.setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER) {
        event.consume();
        follow(link, line);
      }
    });
    Label words = new Label(line.words());
    words.getStyleClass().add("changed-day-words");
    words.setWrapText(true);
    VBox both = new VBox(link, words);
    both.getStyleClass().add("changed-day-row");
    return both;
  }

  private void follow(Hyperlink link, ChangedDay.Line line) {
    link.setVisited(false);
    open.accept(asked.orElseThrow().day(), line);
  }

  /** What is listed. */
  public ChangedDay shown() {
    return shown;
  }

  /** The lines, from the top. */
  public List<Hyperlink> lines() {
    return rows.getChildren().stream()
        .filter(VBox.class::isInstance)
        .map(row -> (Hyperlink) ((VBox) row).getChildren().getFirst())
        .toList();
  }
}
