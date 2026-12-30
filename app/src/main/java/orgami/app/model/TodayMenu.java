package orgami.app.model;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.BlockedTasks;

/**
 * What the menu bar says of today: the lines that the agenda has for it, without the entries that
 * are done. Immutable.
 *
 * @param title today, with its date
 * @param lines the first ones, each entry once
 * @param more how many others there are, in words; nothing if there are none
 */
public record TodayMenu(String title, List<Line> lines, Optional<String> more) {
  /** A menu is for a glance: the window has the rest. */
  static final int MAX_LINES = 15;

  static final int MAX_LENGTH = 60;

  /** An entry and what is said of it. */
  public record Line(String text, EntryInfo entry) {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Line[length=" + text.length() + "]";
    }
  }

  public TodayMenu {
    lines = List.copyOf(lines);
  }

  /** Returns the lines for a state of the files. Not on the JavaFX Application Thread. */
  public static TodayMenu of(SessionState state, Messages messages) {
    Background.requireBackground();
    DateWords words = new DateWords(messages, state.today());
    Set<EntryInfo> known = new HashSet<>();
    BlockedTasks blocked = new BlockedTasks(state.preferences());
    List<AgendaItem> items =
        state
            .content()
            .agenda()
            .items(state.content().listedFiles(), state.today(), state.today(), state.today())
            .stream()
            .filter(TodayMenu::isToDo)
            .filter(item -> blocked.look(item) != BlockedTasks.Look.HIDDEN)
            .filter(item -> known.add(item.entry()))
            .toList();
    int others = Math.max(0, items.size() - MAX_LINES);
    return new TodayMenu(
        words.title(state.today()),
        items.stream()
            .limit(MAX_LINES)
            .map(item -> new Line(text(item, words, messages), item.entry()))
            .toList(),
        others == 0 ? Optional.empty() : Optional.of(messages.count("presence.more", others)));
  }

  private static boolean isToDo(AgendaItem item) {
    boolean here =
        switch (item.kind()) {
          case SCHEDULED,
              SCHEDULED_REMINDER,
              DEADLINE,
              DEADLINE_WARNING,
              DEADLINE_OVERDUE,
              TIMESTAMP,
              RANGE,
              SEXP,
              NOTE ->
              true;
          // What was done, and what only Emacs knows the days of.
          case CLOSED, CLOCK, STATE, DIARY -> false;
        };
    return here && item.entry().state().filter(EntryInfo.State.DONE::equals).isEmpty();
  }

  private static String text(AgendaItem item, DateWords words, Messages messages) {
    // A line of a menu is one line.
    String plain =
        item.text()
            .map(text -> TitleRuns.plain(TitleRuns.of(text)))
            .filter(text -> !text.isBlank())
            .orElseGet(() -> TitleRuns.plain(TitleRuns.of(item.entry())))
            .replaceAll("\\p{Cntrl}+", " ")
            .strip();
    String title = plain.isEmpty() ? messages.text("list.untitled") : shortened(plain);
    String line =
        item.time()
            .map(time ->
                messages.text("presence.line", words.time(time.start(), Optional.empty()), title))
            .orElse(title);
    boolean deadline =
        Stream.of(
                AgendaItem.Kind.DEADLINE,
                AgendaItem.Kind.DEADLINE_WARNING,
                AgendaItem.Kind.DEADLINE_OVERDUE)
            .anyMatch(item.kind()::equals);
    return deadline && item.date().isPresent()
        ? messages.text(
            "presence.deadline",
            line,
            messages.text("date.deadline", words.relative(item.date().get())))
        : line;
  }

  private static String shortened(String title) {
    if (title.codePointCount(0, title.length()) <= MAX_LENGTH) {
      return title;
    }
    return title.substring(0, title.offsetByCodePoints(0, MAX_LENGTH - 1)).stripTrailing() + "…";
  }
}
