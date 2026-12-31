package orgami.app.model;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.MenuBarPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.BlockedTasks;
import orgami.engine.view.ViewEvaluator;

/**
 * What the menu bar says of today: the lines that the agenda has for it, without the entries that
 * are done; or, if the preferences name one, the entries of a view. Immutable.
 *
 * @param title today, with its date, or the name of the view
 * @param lines the first ones, each entry once
 * @param more how many others there are, in words; nothing if there are none
 * @param view the view whose entries they are; nothing for today
 */
public record TodayMenu(
    String title, List<Line> lines, Optional<String> more, Optional<ViewPreferences> view) {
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
    MenuBarPreferences wanted = state.preferences().menuBar();
    DateWords words = new DateWords(messages, state.today());
    // A name that no view has is a warning of the preferences.
    Optional<ViewPreferences> view =
        state.preferences().views().stream()
            .filter(one -> one.name().equals(wanted.view()))
            .findFirst();
    List<Item> items = view.map(one -> itemsOf(one, state)).orElseGet(() -> itemsOfToday(state));
    // A menu is for a glance: the window has the rest.
    int others = Math.max(0, items.size() - wanted.items());
    return new TodayMenu(
        view.map(ViewPreferences::name).orElseGet(() -> words.title(state.today())),
        items.stream()
            .limit(wanted.items())
            .map(item -> new Line(text(item, words, messages, wanted.titleLength()), item.entry()))
            .toList(),
        others == 0 ? Optional.empty() : Optional.of(messages.count("presence.more", others)),
        view);
  }

  /** An entry, and why the agenda lists it, if it does. */
  private record Item(EntryInfo entry, Optional<AgendaItem> reason) {}

  /** Returns the entries of a view in its order, whatever it asks for, each once. */
  private static List<Item> itemsOf(ViewPreferences view, SessionState state) {
    Set<EntryInfo> known = new HashSet<>();
    return new ViewEvaluator(state.preferences(), state.content().agenda())
        .evaluate(view, state.content().listedFiles(), state.today()).blocks().stream()
            .flatMap(block -> block.groups().stream())
            .flatMap(group -> group.rows().stream())
            .filter(row -> known.add(row.entry()))
            .map(row -> new Item(row.entry(), row.item()))
            .toList();
  }

  private static List<Item> itemsOfToday(SessionState state) {
    Set<EntryInfo> known = new HashSet<>();
    BlockedTasks blocked = new BlockedTasks(state.preferences());
    return state
        .content()
        .agenda()
        .items(state.content().listedFiles(), state.today(), state.today(), state.today())
        .stream()
        .filter(item -> isToDo(item, state.preferences().menuBar().show()))
        .filter(item -> blocked.look(item) != BlockedTasks.Look.HIDDEN)
        .filter(item -> known.add(item.entry()))
        .map(item -> new Item(item.entry(), Optional.of(item)))
        .toList();
  }

  private static boolean isToDo(AgendaItem item, List<MenuBarPreferences.Line> wanted) {
    boolean here =
        switch (item.kind()) {
          case SCHEDULED -> wanted.contains(MenuBarPreferences.Line.SCHEDULED);
          case SCHEDULED_REMINDER, DEADLINE_OVERDUE ->
              wanted.contains(MenuBarPreferences.Line.LATE);
          case DEADLINE -> wanted.contains(MenuBarPreferences.Line.DEADLINE);
          case DEADLINE_WARNING -> wanted.contains(MenuBarPreferences.Line.WARNING);
          case TIMESTAMP, RANGE, INACTIVE -> wanted.contains(MenuBarPreferences.Line.TIMESTAMP);
          case SEXP -> wanted.contains(MenuBarPreferences.Line.DIARY);
          // A task of the note of the day has no date of its own that could be unwanted.
          case NOTE -> true;
          // What was done, and what only Emacs knows the days of.
          case CLOSED, CLOCK, STATE, DIARY -> false;
        };
    return here && item.entry().state().filter(EntryInfo.State.DONE::equals).isEmpty();
  }

  private static String text(Item entry, DateWords words, Messages messages, int longest) {
    Optional<AgendaItem> reason = entry.reason();
    // A line of a menu is one line.
    String plain =
        reason
            .flatMap(AgendaItem::text)
            .map(text -> TitleRuns.plain(TitleRuns.of(text)))
            .filter(text -> !text.isBlank())
            .orElseGet(() -> TitleRuns.plain(TitleRuns.of(entry.entry())))
            .replaceAll("\\p{Cntrl}+", " ")
            .strip();
    String title = plain.isEmpty() ? messages.text("list.untitled") : shortened(plain, longest);
    String line =
        reason
            .flatMap(AgendaItem::time)
            .map(time ->
                messages.text("presence.line", words.time(time.start(), Optional.empty()), title))
            .orElse(title);
    return reason
        .filter(item ->
            Set.of(
                    AgendaItem.Kind.DEADLINE,
                    AgendaItem.Kind.DEADLINE_WARNING,
                    AgendaItem.Kind.DEADLINE_OVERDUE)
                .contains(item.kind()))
        .flatMap(AgendaItem::date)
        .map(date ->
            messages.text(
                "presence.deadline", line, messages.text("date.deadline", words.relative(date))))
        .orElse(line);
  }

  private static String shortened(String title, int longest) {
    if (title.codePointCount(0, title.length()) <= longest) {
      return title;
    }
    return title.substring(0, title.offsetByCodePoints(0, longest - 1)).stripTrailing() + "…";
  }
}
