package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The table of names, and that the code which calls the system takes each name from it. */
class EventKitNamesTest {
  private static final Path PLATFORM = Path.of("src/main/java/orgami/app/platform");

  // --- The table -------------------------------------------------------------

  @Test
  void aNumberIsThatOfOneRow() {
    assertEquals(
        EventKitNames.values().length,
        Arrays.stream(EventKitNames.values()).map(EventKitNames::number).distinct().count());
  }

  /** The user is shown a number, and says it: that of a row never changes. */
  @Test
  void theNumbersStay() {
    assertEquals(100, EventKitNames.STORE_NEW.number());
    assertEquals(107, EventKitNames.STORE_EVENTS.number());
    assertEquals(109, EventKitNames.STORE_REMINDERS.number());
    assertEquals(207, EventKitNames.EVENT_ADDRESS.number());
    assertEquals(302, EventKitNames.CALENDAR_SOURCE.number());
    assertEquals(400, EventKitNames.SOURCE_TITLE.number());
    assertEquals(507, EventKitNames.REMINDER_PRIORITY.number());
    assertEquals(652, EventKitNames.CENTER_FORGET.number());
    assertEquals(664, EventKitNames.PARTS_MINUTE.number());
    assertEquals(710, EventKitNames.COLOR_SPACE.number());
  }

  @Test
  void theRowsOfAMissingClassAreMissing() {
    assertEquals(List.of(), EventKitNames.ofMissingClasses(_ -> true));
    assertEquals(
        List.of(EventKitNames.SOURCE_TITLE, EventKitNames.ADDRESS_TEXT),
        EventKitNames.ofMissingClasses(name -> !Set.of("EKSource", "NSURL").contains(name)));
  }

  private static List<EventKitNames> missing(boolean ofClass, EventKitNames... unknown) {
    List<EventKitNames> all = List.of(unknown);
    return EventKitNames.missingOfStore(
        ofClass,
        row -> {
          assertEquals("EKEventStore", row.owner());
          assertEquals(ofClass, row.ofClass());
          return !all.contains(row);
        });
  }

  @Test
  void theStoreIsAskedForWhatIsSentToIt() {
    assertEquals(List.of(), missing(true));
    assertEquals(List.of(), missing(false));
    assertEquals(List.of(EventKitNames.STORE_STATUS), missing(true, EventKitNames.STORE_STATUS));
    assertEquals(
        List.of(EventKitNames.STORE_EVENTS),
        missing(false, EventKitNames.STORE_EVENTS, EventKitNames.EVENT_TITLE));
  }

  @Test
  void oneFormOfAQuestionIsEnough() {
    EventKitNames older = EventKitNames.STORE_ASK;
    EventKitNames events = EventKitNames.STORE_ASK_EVENTS;
    EventKitNames reminders = EventKitNames.STORE_ASK_REMINDERS;
    assertTrue(events.isSinceMacOs14() && reminders.isSinceMacOs14() && !older.isSinceMacOs14());

    assertEquals(List.of(), missing(false, events, reminders));
    assertEquals(List.of(), missing(false, older));
    assertEquals(List.of(older, events), missing(false, older, events));
    assertEquals(List.of(older, events, reminders), missing(false, older, events, reminders));
  }

  @Test
  void theCodeIsTheLowestNumber() {
    assertEquals(OptionalInt.empty(), EventKitNames.code(List.of()));
    assertEquals(
        OptionalInt.of(105),
        EventKitNames.code(List.of(EventKitNames.STORE_EVENTS, EventKitNames.STORE_CALENDARS)));
  }

  // --- The code that calls the system ------------------------------------------

  /** A text or a comment, whichever begins first. */
  private static final Pattern COMMENT_OR_TEXT =
      Pattern.compile("//[^\\n]*|/\\*.*?\\*/|\"(?:\\\\.|[^\"\\\\\\n])*\"", Pattern.DOTALL);

  /** A call of {@link MacRuntime}, or a reference to a method of it. */
  private static final Pattern USE =
      Pattern.compile("\\bMacRuntime\\s*(?:\\.\\s*(\\w+)\\s*\\(|::\\s*(\\w+))");

  /** Those that take a name after the object, or first. */
  private static final Set<String> NAME_SECOND =
      Set.of("send", "run", "number", "decimal", "flag", "answers", "hasClassMethod");

  private static final Set<String> NAME_FIRST = Set.of("selector", "classNamed", "hasClass");

  /** Only a row has these methods. */
  private static final Pattern OF_A_ROW = Pattern.compile("[\\w.]+\\.(?:selector|owner)\\(\\)");

  /** The selector of a class that the application makes, and nothing of Apple's. */
  private static final String OWN = "CHANGED";

  /** Returns the uses of a name that is not taken from the table. */
  private static List<String> outsideTheTable(String source) {
    String code =
        COMMENT_OR_TEXT
            .matcher(source)
            .replaceAll(found ->
                found.group().startsWith("\"") ? Matcher.quoteReplacement(found.group()) : " ");
    List<String> findings = new ArrayList<>();
    if (code.contains("import static orgami.app.platform.MacRuntime")) {
      findings.add("import static");
    }
    Matcher use = USE.matcher(code);
    while (use.find()) {
      if (use.group(2) != null) {
        // Given to the table, which asks it for its own classes.
        if (isOfAName(use.group(2))
            && !code.startsWith("EventKitNames.ofMissingClasses(", use.start() - 31)) {
          findings.add("::" + use.group(2));
        }
        continue;
      }
      String method = use.group(1);
      if (method.equals("message")) {
        findings.add("message");
      } else if (isOfAName(method)) {
        List<String> arguments = arguments(code, use.end());
        int place = NAME_FIRST.contains(method) ? 0 : 1;
        String name = arguments.size() > place ? arguments.get(place) : "";
        if (!OF_A_ROW.matcher(name).matches() && !(method.equals("selector") && name.equals(OWN))) {
          findings.add(name);
        }
      }
    }
    return findings;
  }

  private static boolean isOfAName(String method) {
    return NAME_FIRST.contains(method) || NAME_SECOND.contains(method);
  }

  /** Returns the arguments of a call; no text in this code has a parenthesis or a comma. */
  private static List<String> arguments(String code, int start) {
    List<String> arguments = new ArrayList<>();
    int depth = 0;
    int begin = start;
    for (int i = start; ; i++) {
      char c = code.charAt(i);
      if (depth == 0 && (c == ',' || c == ')')) {
        arguments.add(code.substring(begin, i).strip());
        begin = i + 1;
        if (c == ')') {
          return arguments;
        }
      } else if (c == '(') {
        depth++;
      } else if (c == ')') {
        depth--;
      }
    }
  }

  @Test
  void nothingIsSentThatIsNotARow() throws IOException {
    String source = Files.readString(PLATFORM.resolve("MacEventKit.java"));
    assertEquals(List.of(), outsideTheTable(source));
    // It does not pass on nothing.
    assertTrue(USE.matcher(source).results().count() > 30);
    assertTrue(source.contains("String CHANGED = \"changed:\";"));
  }

  @Test
  void theReaderNamesNothingItself() throws IOException {
    String source = Files.readString(PLATFORM.resolve("EventKitReader.java"));
    assertEquals(
        Set.of("\"\""),
        COMMENT_OR_TEXT
            .matcher(source)
            .results()
            .map(found -> found.group())
            .filter(text -> text.startsWith("\""))
            .collect(Collectors.toSet()));
    assertFalse(source.contains("java.lang.foreign"));
  }

  @Test
  void aNameOutsideTheTableIsFound() {
    assertEquals(
        List.of(
            "import static",
            "\"startDate\"",
            "\"new\"",
            "\"EKEventStore\"",
            "\"is\" + name",
            "TITLE",
            "\"reset\"",
            "message",
            "::send"),
        outsideTheTable(
            """
            import static orgami.app.platform.MacRuntime.send;
            class MacEventKit {
              // MacRuntime.send(event, "inAComment")
              void a() {
                MacRuntime.send(event, "startDate");
                MacRuntime.send(MacRuntime.classNamed("EKEventStore"), "new");
                MacRuntime.flag(first(event, 1), "is" + name);
                MacRuntime.decimal(event, TITLE);
                MacRuntime.run(center(), row.selector(), MacRuntime.selector("reset"));
                MacRuntime.message(null, ADDRESS);
                all.map(MacRuntime::send);
                MacRuntime.send(event, EventKitNames.EVENT_TITLE.selector());
                MacRuntime.run(center(), row.selector(), MacRuntime.selector(CHANGED));
                MacRuntime.present(event, "an event");
                EventKitNames.ofMissingClasses(MacRuntime::hasClass);
              }
            }
            """));
  }

  /** A row that nothing sends would be one more reason to have no calendar. */
  @Test
  void eachRowIsUsed() throws IOException {
    String code =
        Files.readString(PLATFORM.resolve("MacEventKit.java"))
            + Files.readString(PLATFORM.resolve("EventKitReader.java"));
    Set<EventKitNames> unused = EnumSet.noneOf(EventKitNames.class);
    for (EventKitNames row : EventKitNames.values()) {
      if (!code.contains("EventKitNames." + row.name())) {
        unused.add(row);
      }
    }
    // MacRuntime sends it, for every native part.
    assertEquals(Set.of(EventKitNames.TEXT_OF), unused);
  }
}
