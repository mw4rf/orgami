package orgami.app.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemCalendar.State;

/**
 * The calendars and the lists of reminders of every source that is on, as the panel Calendars and
 * the sidebar show them, each with its box (plan/UI.md §16). Immutable and pure.
 *
 * @param sources those that are on, in the order in which they are shown
 */
public record CalendarLines(List<Source> sources) {
  /** What there is while no source is on. */
  public static final CalendarLines NONE = new CalendarLines(List.of());

  /** A source, as the user knows it. In the order of the panel. */
  public enum Group {
    SYSTEM,
    REMINDERS,
    ADDRESSES,
    FILES;

    static Group of(CalendarInfo calendar) {
      return switch (calendar.origin()) {
        case SYSTEM ->
            switch (calendar.kind()) {
              case EVENTS -> SYSTEM;
              case REMINDERS -> REMINDERS;
            };
        case SUBSCRIPTION -> ADDRESSES;
        case FILE -> FILES;
      };
    }

    private String title(Messages messages) {
      return messages.text("calendars.source." + name().toLowerCase(Locale.ROOT));
    }
  }

  /**
   * How a source stands.
   *
   * @param words what the user is told of it; may be empty
   */
  public record Reading(State state, String words) {}

  /**
   * Which calendar a line is about; it is the same in the next state of the source.
   *
   * @param nth which one it is among those of the source that are alike
   */
  public record Id(Group group, CalendarInfo calendar, int nth) {}

  /**
   * One calendar.
   *
   * @param shown whether its box is checked
   * @param named whether the preferences can name it; else its box cannot be changed
   * @param unread a few words if it is not read, such as since when
   */
  public record Line(Id id, boolean shown, boolean named, Optional<String> unread) {
    public CalendarInfo calendar() {
      return id.calendar();
    }

    /** What a screen reader says: the name, the account, whether it is shown, and if not read. */
    public String spoken(Messages messages) {
      return Stream.of(
              Optional.of(calendar().name()).filter(name -> !name.isBlank()),
              calendar().account(),
              Optional.of(messages.text(shown ? "calendars.shown" : "calendars.hidden")),
              unread)
          .flatMap(Optional::stream)
          .collect(Collectors.joining(", "));
    }

    /** What is shown as its name. */
    public String label(Messages messages) {
      return calendar().name().isBlank() ? messages.text("calendars.no-name") : calendar().name();
    }
  }

  /**
   * The calendars of an account.
   *
   * @param title the account; empty if there is only one, or for those without one
   */
  public record Account(Optional<String> title, List<Line> lines) {
    public Account {
      lines = List.copyOf(lines);
    }

    /** Says no name: a log or a report may hold this. */
    @Override
    public String toString() {
      return "Account[" + lines.size() + "]";
    }
  }

  /**
   * A source that is on.
   *
   * @param word a few words if it has no calendar to show: why; else empty
   */
  public record Source(
      Group group, String title, String word, Reading reading, List<Account> accounts) {
    public Source {
      accounts = List.copyOf(accounts);
    }

    /** Returns its calendars, whatever their account. */
    public List<Line> lines() {
      return accounts.stream().flatMap(account -> account.lines().stream()).toList();
    }

    /** What its button says if the user can have it read: the system asks, or it is tried again. */
    public Optional<String> ask(Messages messages) {
      return switch (reading.state()) {
        case NOT_ASKED -> Optional.of(messages.text("calendar.system.ask"));
        case ENDED_THE_APPLICATION -> Optional.of(messages.text("presence.try-again"));
        case OFF, ALLOWED, REFUSED, NOT_AVAILABLE, FAILED -> Optional.empty();
      };
    }

    /** What is to be read under its title: why there is nothing, where no button helps. */
    public Optional<String> why() {
      return switch (reading.state()) {
        case REFUSED, NOT_AVAILABLE, FAILED ->
            Optional.of(reading.words()).filter(words -> !words.isEmpty());
        case OFF, ALLOWED, NOT_ASKED, ENDED_THE_APPLICATION -> Optional.empty();
      };
    }
  }

  public CalendarLines {
    sources = List.copyOf(sources);
  }

  /** Whether no source is on. */
  public boolean isEmpty() {
    return sources.isEmpty();
  }

  public Optional<Source> source(Group group) {
    return sources.stream().filter(source -> source.group() == group).findFirst();
  }

  public Optional<Line> line(Id id) {
    return source(id.group())
        .flatMap(
            source -> source.lines().stream().filter(line -> line.id().equals(id)).findFirst());
  }

  /**
   * Makes the lines.
   *
   * @param calendars those of every source, hidden or not
   * @param names what the preferences show
   * @param on the sources that are on
   * @param unread says in a few words that a calendar is not read, if it is not
   */
  public static CalendarLines of(
      Collection<CalendarInfo> calendars,
      CalendarNames names,
      Map<Group, Reading> on,
      Function<CalendarInfo, Optional<String>> unread,
      Messages messages) {
    Map<Group, List<CalendarInfo>> found =
        calendars.stream().collect(Collectors.groupingBy(Group::of));
    List<Source> sources = new ArrayList<>();
    new TreeMap<>(on)
        .forEach((group, reading) -> {
          List<Account> accounts =
              accounts(
                  group,
                  once(found.getOrDefault(group, List.of())),
                  id ->
                      new Line(
                          id,
                          names.shows(id.calendar()),
                          CalendarNames.itemFor(id.calendar(), calendars).isPresent(),
                          unread.apply(id.calendar())));
          String word = accounts.isEmpty() ? word(reading.state(), messages) : "";
          sources.add(new Source(group, group.title(messages), word, reading, accounts));
        });
    return new CalendarLines(sources);
  }

  /**
   * A file with events and reminders is two calendars with one name, which no item of the
   * preferences tells apart: for the user it is one.
   */
  private static List<CalendarInfo> once(List<CalendarInfo> calendars) {
    return calendars.stream()
        .filter(one ->
            one.kind() == CalendarInfo.Kind.EVENTS
                || one.origin() == CalendarInfo.Origin.SYSTEM
                || calendars.stream()
                    .noneMatch(other ->
                        other.kind() == CalendarInfo.Kind.EVENTS
                            && other.name().equals(one.name())
                            && other.color().equals(one.color())))
        .toList();
  }

  /** The system gives its calendars in no order; files and addresses are as the user wrote them. */
  private static List<Account> accounts(
      Group group, List<CalendarInfo> calendars, Function<Id, Line> line) {
    List<CalendarInfo> ordered =
        group == Group.SYSTEM || group == Group.REMINDERS
            ? calendars.stream()
                .sorted(
                    Comparator.comparing(
                            (CalendarInfo one) -> one.account().orElse(""), SidebarModel.BY_NAME)
                        .thenComparing(CalendarInfo::name, SidebarModel.BY_NAME))
                .toList()
            : calendars;
    Map<Optional<String>, List<Line>> byAccount = new LinkedHashMap<>();
    Map<CalendarInfo, Integer> alike = new LinkedHashMap<>();
    for (CalendarInfo calendar : ordered) {
      int nth = alike.merge(calendar, 1, Integer::sum) - 1;
      byAccount
          .computeIfAbsent(calendar.account(), _ -> new ArrayList<>())
          .add(line.apply(new Id(group, calendar, nth)));
    }
    boolean several = byAccount.size() > 1;
    return byAccount.entrySet().stream()
        .map(one -> new Account(one.getKey().filter(_ -> several), one.getValue()))
        .toList();
  }

  private static String word(State state, Messages messages) {
    return switch (state) {
      // It has not answered yet.
      case OFF -> "";
      case ALLOWED -> messages.text("calendars.none");
      case NOT_ASKED -> messages.text("calendars.never-asked");
      case REFUSED -> messages.text("calendars.not-allowed");
      case NOT_AVAILABLE -> messages.text("calendars.not-available");
      case FAILED -> messages.text("calendars.not-read");
      case ENDED_THE_APPLICATION -> messages.text("calendars.stopped");
    };
  }
}
