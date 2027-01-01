package orgami.app.platform;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Every message that the calendar and the reminders of macOS send, by name (DEC-052). A test reads
 * each name in the headers of Apple; the program asks the system for it before it sends it. This
 * class itself calls nothing.
 *
 * <p>Not here: what {@link MacRuntime} sends of its own, for every native part ({@code
 * respondsToSelector:}).
 */
enum EventKitNames {
  // --- The store: without one of these there is no calendar -------------------

  STORE_NEW(100, "EKEventStore", "new", true, "objc/NSObject.h:72"),
  STORE_STATUS(101, "EKEventStore", "authorizationStatusForEntityType:", true, "EKEventStore.h:52"),
  /** The form before macOS 14, for events and reminders. */
  STORE_ASK(
      102, "EKEventStore", "requestAccessToEntityType:completion:", false, "EKEventStore.h:90"),
  STORE_ASK_EVENTS(
      103,
      "EKEventStore",
      "requestFullAccessToEventsWithCompletion:",
      false,
      "EKEventStore.h:84",
      STORE_ASK),
  STORE_ASK_REMINDERS(
      104,
      "EKEventStore",
      "requestFullAccessToRemindersWithCompletion:",
      false,
      "EKEventStore.h:88",
      STORE_ASK),
  STORE_CALENDARS(105, "EKEventStore", "calendarsForEntityType:", false, "EKEventStore.h:140"),
  STORE_EVENT_PREDICATE(
      106,
      "EKEventStore",
      "predicateForEventsWithStartDate:endDate:calendars:",
      false,
      "EKEventStore.h:331"),
  STORE_EVENTS(107, "EKEventStore", "eventsMatchingPredicate:", false, "EKEventStore.h:299"),
  STORE_REMINDER_PREDICATE(
      108, "EKEventStore", "predicateForRemindersInCalendars:", false, "EKEventStore.h:394"),
  STORE_REMINDERS(
      109,
      "EKEventStore",
      "fetchRemindersMatchingPredicate:completion:",
      false,
      "EKEventStore.h:379"),

  // --- What is read: without one of these a field is empty --------------------

  EVENT_TITLE(200, "EKEvent", "title", false, "EKCalendarItem.h:77"),
  EVENT_START(201, "EKEvent", "startDate", false, "EKEvent.h:78"),
  EVENT_END(202, "EKEvent", "endDate", false, "EKEvent.h:86"),
  EVENT_ALL_DAY(203, "EKEvent", "isAllDay", false, "EKEvent.h:67"),
  EVENT_CALENDAR(204, "EKEvent", "calendar", false, "EKCalendarItem.h:33"),
  EVENT_PLACE(205, "EKEvent", "location", false, "EKCalendarItem.h:78"),
  EVENT_NOTES(206, "EKEvent", "notes", false, "EKCalendarItem.h:79"),
  EVENT_ADDRESS(207, "EKEvent", "URL", false, "EKCalendarItem.h:80"),

  CALENDAR_TITLE(300, "EKCalendar", "title", false, "EKCalendar.h:72"),
  CALENDAR_COLOR(301, "EKCalendar", "color", false, "EKCalendar.h:115"),
  CALENDAR_SOURCE(302, "EKCalendar", "source", false, "EKCalendar.h:57"),

  SOURCE_TITLE(400, "EKSource", "title", false, "EKSource.h:21"),

  REMINDER_TITLE(500, "EKReminder", "title", false, "EKCalendarItem.h:77"),
  REMINDER_CALENDAR(501, "EKReminder", "calendar", false, "EKCalendarItem.h:33"),
  REMINDER_NOTES(502, "EKReminder", "notes", false, "EKCalendarItem.h:79"),
  REMINDER_ADDRESS(503, "EKReminder", "URL", false, "EKCalendarItem.h:80"),
  REMINDER_DUE(504, "EKReminder", "dueDateComponents", false, "EKReminder.h:48"),
  REMINDER_DONE(505, "EKReminder", "isCompleted", false, "EKReminder.h:61"),
  REMINDER_DONE_AT(506, "EKReminder", "completionDate", false, "EKReminder.h:67"),
  REMINDER_PRIORITY(507, "EKReminder", "priority", false, "EKReminder.h:76"),

  // --- Foundation and AppKit --------------------------------------------------

  ARRAY_COUNT(600, "NSArray", "count", false, "NSArray.h:100"),
  ARRAY_AT(601, "NSArray", "objectAtIndex:", false, "NSArray.h:108"),
  DATE_OF(610, "NSDate", "dateWithTimeIntervalSince1970:", true, "NSDate.h:174"),
  DATE_SECONDS(611, "NSDate", "timeIntervalSince1970", false, "NSDate.h:95"),
  ADDRESS_TEXT(620, "NSURL", "absoluteString", false, "NSURL.h:213"),
  /** Sent by {@link MacRuntime#text}. */
  TEXT_CHARACTERS(630, "NSString", "UTF8String", false, "NSString.h:655"),
  /** Sent by {@link MacRuntime#string}. */
  TEXT_OF(631, "NSString", "stringWithUTF8String:", true, "NSString.h:1018"),
  BUNDLE_MAIN(640, "NSBundle", "mainBundle", true, "NSBundle.h:110"),
  BUNDLE_INFO(641, "NSBundle", "objectForInfoDictionaryKey:", false, "NSBundle.h:462"),
  CENTER_DEFAULT(650, "NSNotificationCenter", "defaultCenter", true, "NSNotification.h:112"),
  CENTER_OBSERVE(
      651,
      "NSNotificationCenter",
      "addObserver:selector:name:object:",
      false,
      "NSNotification.h:130"),
  CENTER_FORGET(652, "NSNotificationCenter", "removeObserver:", false, "NSNotification.h:158"),
  PARTS_YEAR(660, "NSDateComponents", "year", false, "NSCalendar.h:776"),
  PARTS_MONTH(661, "NSDateComponents", "month", false, "NSCalendar.h:778"),
  PARTS_DAY(662, "NSDateComponents", "day", false, "NSCalendar.h:780"),
  PARTS_HOUR(663, "NSDateComponents", "hour", false, "NSCalendar.h:782"),
  PARTS_MINUTE(664, "NSDateComponents", "minute", false, "NSCalendar.h:784"),

  COLOR_CONVERTED(700, "NSColor", "colorUsingColorSpace:", false, "NSColor.h:161"),
  COLOR_RED(701, "NSColor", "redComponent", false, "NSColor.h:331"),
  COLOR_GREEN(702, "NSColor", "greenComponent", false, "NSColor.h:332"),
  COLOR_BLUE(703, "NSColor", "blueComponent", false, "NSColor.h:333"),
  COLOR_SPACE(710, "NSColorSpace", "sRGBColorSpace", true, "NSColorSpace.h:52");

  /** The class that no calendar goes without. */
  private static final String STORE = "EKEventStore";

  private final int number;
  private final String owner;
  private final String selector;
  private final boolean ofClass;
  private final String declared;
  private final Optional<EventKitNames> older;

  EventKitNames(int number, String owner, String selector, boolean ofClass, String declared) {
    this(number, owner, selector, ofClass, declared, null);
  }

  EventKitNames(
      int number,
      String owner,
      String selector,
      boolean ofClass,
      String declared,
      EventKitNames older) {
    this.number = number;
    this.owner = owner;
    this.selector = selector;
    this.ofClass = ofClass;
    this.declared = "SDK 27.0, " + declared;
    this.older = Optional.ofNullable(older);
  }

  /** Returns the code that the user is shown. It never changes, nor is it given to another row. */
  int number() {
    return number;
  }

  /** Returns the name of the class of the object that it is sent to, or of the class itself. */
  String owner() {
    return owner;
  }

  String selector() {
    return selector;
  }

  /** Whether it is sent to the class; else to an instance. */
  boolean ofClass() {
    return ofClass;
  }

  /** Returns where Apple declares it, for whoever reads this; nothing depends on it. */
  String declared() {
    return declared;
  }

  /** Returns what is sent instead before macOS 14; empty for what every system has. */
  Optional<EventKitNames> older() {
    return older;
  }

  boolean isSinceMacOs14() {
    return older.isPresent();
  }

  /** Returns the rows of the classes that a system does not have. */
  static List<EventKitNames> ofMissingClasses(Predicate<String> hasClass) {
    List<String> missing =
        rows().map(EventKitNames::owner).distinct().filter(hasClass.negate()).toList();
    return rows().filter(row -> missing.contains(row.owner)).toList();
  }

  /**
   * Returns the rows of the store that a system does not know. One that has an older form is
   * missing only if both are, and so is the older one.
   *
   * @param ofClass whether to ask for what is sent to the class; else to the store
   */
  static List<EventKitNames> missingOfStore(boolean ofClass, Predicate<EventKitNames> answers) {
    List<EventKitNames> missing =
        rows()
            .filter(row -> row.owner.equals(STORE) && row.ofClass == ofClass)
            .filter(answers.negate())
            .toList();
    return missing.stream()
        .filter(row ->
            row.older.map(missing::contains).orElse(true)
                && (!row.isOlder() || row.newer().anyMatch(missing::contains)))
        .toList();
  }

  /** Returns the lowest number of some rows; empty without one. */
  static OptionalInt code(List<EventKitNames> rows) {
    return rows.stream().mapToInt(EventKitNames::number).min();
  }

  private boolean isOlder() {
    return newer().findAny().isPresent();
  }

  private Stream<EventKitNames> newer() {
    return rows().filter(row -> row.older.filter(this::equals).isPresent());
  }

  private static Stream<EventKitNames> rows() {
    return Arrays.stream(values());
  }
}
