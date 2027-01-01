package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarLines.Group;
import orgami.app.model.CalendarLines.Line;
import orgami.app.model.CalendarLines.Reading;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemCalendar.State;

/** What the panel Calendars shows, and what a click makes of the preferences. */
class CalendarLinesTest {
  private static final Messages MESSAGES = Messages.load(Language.ENGLISH);
  private static final CalendarInfo HOME = system("Home", "Kim");
  private static final CalendarInfo WORK = system("Work", "Kim");
  private static final CalendarInfo OTHER_WORK = system("Work", "Lee");
  private static final CalendarInfo TEAM = plain("Team", Origin.SUBSCRIPTION, Kind.EVENTS);
  private static final List<CalendarInfo> ALL = List.of(WORK, OTHER_WORK, HOME, TEAM);

  private static CalendarInfo system(String name, String account) {
    return new CalendarInfo(
        name, Optional.of(account), Optional.of("#3366cc"), Kind.EVENTS, Origin.SYSTEM);
  }

  private static CalendarInfo plain(String name, Origin origin, Kind kind) {
    return new CalendarInfo(name, Optional.empty(), Optional.empty(), kind, origin);
  }

  private static CalendarNames names(List<String> only, List<String> hidden) {
    return new CalendarNames(only, hidden);
  }

  private static CalendarLines lines(
      List<CalendarInfo> all, CalendarNames names, Map<Group, Reading> on) {
    return CalendarLines.of(
        all,
        names,
        on,
        calendar -> calendar == TEAM ? Optional.of("not reached") : Optional.empty(),
        MESSAGES);
  }

  /** The lines as a text, one for each. */
  private static List<String> text(CalendarLines lines) {
    List<String> text = new ArrayList<>();
    for (CalendarLines.Source source : lines.sources()) {
      text.add((source.title() + " " + source.word()).strip());
      for (CalendarLines.Account account : source.accounts()) {
        account.title().ifPresent(title -> text.add("- " + title));
        for (Line line : account.lines()) {
          text.add(
              (line.shown() ? "[x] " : "[ ] ")
                  + line.label(MESSAGES)
                  + line.unread().map(word -> " | " + word).orElse(""));
        }
      }
    }
    return text;
  }

  private static Map<Group, Reading> allowed(Group... groups) {
    Map<Group, Reading> on = new TreeMap<>();
    for (Group group : groups) {
      on.put(group, new Reading(State.ALLOWED, ""));
    }
    return on;
  }

  // --- The lines ---------------------------------------------------------------

  @Test
  void eachSourceHasItsTitleAndTheSystemItsAccounts() {
    List<CalendarInfo> all = new ArrayList<>(ALL);
    all.add(
        new CalendarInfo(
            "Errands", Optional.of("Kim"), Optional.empty(), Kind.REMINDERS, Origin.SYSTEM));
    all.add(plain("zoo", Origin.FILE, Kind.EVENTS));
    all.add(plain("ants", Origin.FILE, Kind.EVENTS));

    assertEquals(
        List.of(
            "System",
            "- Kim",
            "[x] Home",
            "[ ] Work",
            "- Lee",
            "[x] Work",
            "Reminders of the system",
            "[x] Errands",
            "By address",
            "[x] Team | not reached",
            "Files",
            "[x] zoo",
            "[x] ants"),
        text(
            lines(
                all,
                names(List.of(), List.of("Kim/Work")),
                allowed(Group.FILES, Group.ADDRESSES, Group.REMINDERS, Group.SYSTEM))));
  }

  @Test
  void aFileWithEventsAndRemindersIsOneCalendar() {
    List<CalendarInfo> all =
        List.of(
            plain("home", Origin.FILE, Kind.EVENTS),
            plain("home", Origin.FILE, Kind.REMINDERS),
            plain("tasks", Origin.FILE, Kind.REMINDERS));
    assertEquals(
        List.of("Files", "[x] home", "[x] tasks"),
        text(lines(all, CalendarNames.ALL, allowed(Group.FILES))));
  }

  @Test
  void twoFilesThatAreAlikeAreTwoLines() {
    CalendarInfo file = plain("home", Origin.FILE, Kind.EVENTS);
    CalendarLines lines = lines(List.of(file, file), CalendarNames.ALL, allowed(Group.FILES));
    List<Line> both = lines.source(Group.FILES).orElseThrow().lines();
    assertEquals(2, both.stream().map(Line::id).distinct().count());
    assertEquals(Optional.of(both.get(1)), lines.line(both.get(1).id()));
  }

  @Test
  void aSourceThatIsNotReadSaysWhy() {
    Map<State, String> words =
        Map.of(
            State.OFF, "",
            State.ALLOWED, "none",
            State.NOT_ASKED, "never asked",
            State.REFUSED, "not allowed",
            State.NOT_AVAILABLE, "not available",
            State.FAILED, "not read",
            State.ENDED_THE_APPLICATION, "stopped");
    for (State state : State.values()) {
      CalendarLines lines =
          lines(List.of(), CalendarNames.ALL, Map.of(Group.SYSTEM, new Reading(state, "Words.")));
      CalendarLines.Source source = lines.source(Group.SYSTEM).orElseThrow();
      assertEquals(words.get(state), source.word());
      assertEquals(
          state == State.NOT_ASKED || state == State.ENDED_THE_APPLICATION,
          source.ask(MESSAGES).isPresent(),
          state.name());
      assertEquals(
          state == State.REFUSED || state == State.NOT_AVAILABLE || state == State.FAILED,
          source.why().isPresent(),
          state.name());
    }
  }

  @Test
  void aLineIsHeardWithItsAccount() {
    List<Line> lines =
        lines(ALL, names(List.of(), List.of("Home")), allowed(Group.SYSTEM, Group.ADDRESSES))
            .sources()
            .stream()
            .flatMap(source -> source.lines().stream())
            .toList();
    assertEquals(
        List.of(
            "Home, Kim, hidden",
            "Work, Kim, shown",
            "Work, Lee, shown",
            "Team, shown, not reached"),
        lines.stream().map(line -> line.spoken(MESSAGES)).toList());
  }

  @Test
  void noNameIsInTheTextOfAnyOfIt() {
    CalendarLines lines = lines(ALL, CalendarNames.ALL, allowed(Group.SYSTEM, Group.ADDRESSES));
    String text = lines.toString();
    for (String name : List.of("Home", "Work", "Team", "Kim", "Lee")) {
      assertFalse(text.contains(name), text);
    }
  }

  // --- What a click makes of the preferences -----------------------------------

  @Test
  void aCalendarIsHiddenByItsNameOrWithItsAccount() {
    assertEquals(
        names(List.of(), List.of("Gone", "Home")),
        names(List.of(), List.of("Gone")).with(HOME, false, ALL));
    assertEquals(names(List.of(), List.of("Kim/Work")), CalendarNames.ALL.with(WORK, false, ALL));
  }

  @Test
  void whatHidesACalendarGoesWhenItIsShown() {
    assertEquals(
        names(List.of(), List.of("Gone")),
        names(List.of(), List.of("Home", "Gone", "Kim/Home")).with(HOME, true, ALL));
  }

  @Test
  void aNameThatHidesTwoIsLeftForTheOther() {
    assertEquals(
        names(List.of(), List.of("Lee/Work")),
        names(List.of(), List.of("Work")).with(WORK, true, ALL));
  }

  @Test
  void withAListOfTheOnlyOnesAClickChangesThatList() {
    CalendarNames home = names(List.of("Home"), List.of());
    assertEquals(names(List.of("Home", "Team"), List.of()), home.with(TEAM, true, ALL));
    assertEquals(home, home.with(TEAM, true, ALL).with(TEAM, false, ALL));
    assertEquals(names(List.of("Home", "Kim/Work"), List.of()), home.with(WORK, true, ALL));
    // A name of two is left for the other one.
    assertEquals(
        names(List.of("Home", "Lee/Work"), List.of()),
        names(List.of("Home", "Work"), List.of()).with(WORK, false, ALL));
    // Hidden wins over the other list.
    assertEquals(home, names(List.of("Home"), List.of("Home")).with(HOME, true, ALL));
  }

  /** An empty list would show them all. */
  @Test
  void theLastOfTheOnlyOnesIsHiddenInstead() {
    assertEquals(
        names(List.of("Home"), List.of("Home")),
        names(List.of("Home"), List.of()).with(HOME, false, ALL));
  }

  @Test
  void whatCannotBeNamedIsLeftAsItIs() {
    CalendarInfo nameless = plain("", Origin.FILE, Kind.EVENTS);
    List<CalendarInfo> all = List.of(HOME, nameless);
    assertSame(CalendarNames.ALL, CalendarNames.ALL.with(nameless, false, all));
    Line line =
        lines(all, CalendarNames.ALL, allowed(Group.FILES))
            .source(Group.FILES)
            .orElseThrow()
            .lines()
            .getFirst();
    assertFalse(line.named());
    assertEquals("(no name)", line.label(MESSAGES));
  }

  /**
   * After any clicks, each box shows what was wanted of it: the calendar that is clicked changes,
   * and no other one but those that the preferences cannot tell from it.
   */
  @Test
  void anyClicksGiveWhatTheBoxesShow() {
    List<String> words = List.of("a", "b", "a/b", "b/a", "/", "", "a/", "é");
    int changed = 0;
    for (int seed = 0; seed < 4000; seed++) {
      Random random = new Random(seed);
      List<CalendarInfo> all = new ArrayList<>();
      for (int i = 1 + random.nextInt(6); i > 0; i--) {
        all.add(
            random.nextInt(3) == 0
                ? plain(pick(words, random), Origin.FILE, Kind.EVENTS)
                : system(pick(words, random), pick(List.of("a", "b", "a/b"), random)));
      }
      CalendarNames names = names(some(words, random), some(words, random));
      for (int click = 0; click < 12; click++) {
        CalendarInfo clicked = pick(all, random);
        boolean shown = names.shows(clicked);
        CalendarNames after = names.with(clicked, !shown, all);
        String about = "seed " + seed + ", click " + click;
        Optional<String> item = CalendarNames.itemFor(clicked, all);
        if (item.isEmpty()) {
          assertEquals(names, after, about);
          continue;
        }
        changed++;
        assertEquals(!shown, after.shows(clicked), about);
        for (CalendarInfo other : all) {
          if (names.shows(other) != after.shows(other)) {
            assertTrue(goesWith(other, clicked, item.get(), all), about);
          }
        }
        // The lines are those of the same rule.
        for (CalendarLines.Source source :
            lines(all, after, allowed(Group.SYSTEM, Group.FILES)).sources()) {
          for (Line line : source.lines()) {
            assertEquals(after.shows(line.calendar()), line.shown(), about);
          }
        }
        names = after;
      }
    }
    assertTrue(changed > 20_000, "clicks: " + changed);
  }

  /** Whether the item of one calendar stands for another one too, so that they go together. */
  private static boolean goesWith(
      CalendarInfo other, CalendarInfo clicked, String item, List<CalendarInfo> all) {
    Optional<String> own = CalendarNames.itemFor(other, all);
    return CalendarNames.standsFor(item, other.name(), other.account())
        || own.isEmpty()
        || all.stream()
            .filter(
                one -> !(one.name().equals(other.name()) && one.account().equals(other.account())))
            .anyMatch(one -> CalendarNames.standsFor(own.get(), one.name(), one.account()));
  }

  /** Where nothing is ambiguous, no other calendar ever changes, and a second click takes back. */
  @Test
  void whereEachHasAnItemOfItsOwnOnlyOneChanges() {
    List<String> words = List.of("a", "b", "c");
    for (int seed = 0; seed < 2000; seed++) {
      Random random = new Random(seed);
      List<CalendarInfo> all = new ArrayList<>();
      for (String account : List.of("x", "y", "z")) {
        for (String word : words) {
          if (random.nextBoolean()) {
            all.add(system(word, account));
          }
        }
      }
      if (all.isEmpty()) {
        continue;
      }
      List<String> items = List.of("a", "b", "c", "x/a", "y/a", "y/b", "z/c");
      CalendarNames names = names(some(items, random), some(items, random));
      for (int click = 0; click < 10; click++) {
        CalendarInfo clicked = pick(all, random);
        CalendarNames after = names.with(clicked, !names.shows(clicked), all);
        CalendarNames back = after.with(clicked, names.shows(clicked), all);
        for (CalendarInfo other : all) {
          String about = "seed " + seed + ", click " + click;
          assertEquals(names.shows(other) != other.equals(clicked), after.shows(other), about);
          assertEquals(names.shows(other), back.shows(other), about);
        }
        names = after;
      }
    }
  }

  private static <T> T pick(List<T> from, Random random) {
    return from.get(random.nextInt(from.size()));
  }

  private static List<String> some(List<String> from, Random random) {
    return random.nextBoolean()
        ? List.of()
        : from.stream().filter(_ -> random.nextInt(4) == 0).toList();
  }
}
