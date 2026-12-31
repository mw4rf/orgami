package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks a calendar against the rules of RFC 5545 that the export must keep, written from the RFC
 * and without any code of the export. Failures name a rule and a line number, never a text.
 */
final class IcalendarRules {
  /** One content line, unfolded. */
  record Property(String name, String parameters, String value) {}

  /** A component with the properties directly in it. */
  record Component(String name, List<Property> properties, List<Component> components) {
    String value(String property) {
      List<Property> found = all(property);
      assertEquals(1, found.size(), property + " of " + name);
      return found.getFirst().value();
    }

    List<Property> all(String property) {
      return properties.stream().filter(p -> p.name().equals(property)).toList();
    }
  }

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT);
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss").withResolverStyle(ResolverStyle.STRICT);

  private static final Map<String, Set<String>> CHILDREN =
      Map.of(
          "", Set.of("VCALENDAR"),
          "VCALENDAR", Set.of("VEVENT", "VTIMEZONE"),
          "VEVENT", Set.of("VALARM"),
          "VTIMEZONE", Set.of("STANDARD", "DAYLIGHT"));

  private IcalendarRules() {}

  /** Returns the only calendar of a stream that keeps every rule; fails on another stream. */
  static Component check(String text) {
    List<String> lines = physicalLines(text);
    Component calendar = components(unfold(lines));
    assertEquals("2.0", calendar.value("VERSION"), "§3.7.4");
    assertFalse(calendar.value("PRODID").isBlank(), "§3.7.3");
    assertTrue(calendar.all("CALSCALE").stream().allMatch(p -> p.value().equals("GREGORIAN")));
    assertFalse(calendar.components().isEmpty(), "§3.6: at least one component");
    Set<String> uids = new HashSet<>();
    for (Component component : calendar.components()) {
      switch (component.name()) {
        case "VEVENT" -> {
          checkEvent(component);
          assertTrue(uids.add(component.value("UID")), "§3.8.4.7: a UID used twice");
        }
        case "VTIMEZONE" -> checkTimeZone(component);
        default -> fail("unexpected component");
      }
    }
    return calendar;
  }

  static List<Component> events(String text) {
    return check(text).components().stream().filter(c -> c.name().equals("VEVENT")).toList();
  }

  /** §3.1: CR LF at the end of each line, 75 octets at most, no control character. */
  static List<String> physicalLines(String text) {
    assertTrue(text.endsWith("\r\n"), "ends without CR LF");
    List<String> lines = List.of(text.substring(0, text.length() - 2).split("\r\n", -1));
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      byte[] octets = line.getBytes(StandardCharsets.UTF_8);
      assertTrue(octets.length <= 75, "line " + i + " has " + octets.length + " octets");
      assertTrue(!line.isEmpty(), "line " + i + " is empty");
      // Half a character, on either side of a fold, would become a question mark.
      assertEquals(line, new String(octets, StandardCharsets.UTF_8), "line " + i + " is no text");
      assertTrue(
          line.chars().allMatch(c -> c == '\t' || c >= 0x20 && c != 0x7F),
          "line " + i + " has a control character");
    }
    return lines;
  }

  static List<String> unfold(List<String> lines) {
    List<String> unfolded = new ArrayList<>();
    for (String line : lines) {
      if (line.startsWith(" ") || line.startsWith("\t")) {
        unfolded.add(unfolded.removeLast() + line.substring(1));
      } else {
        unfolded.add(line);
      }
    }
    return unfolded;
  }

  /** §3.3.11: the text that a value means. */
  static String unescape(String value) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      assertTrue(c != ';' && c != ',', "a separator that is not escaped");
      if (c != '\\') {
        text.append(c);
        continue;
      }
      assertTrue(++i < value.length(), "ends with a backslash");
      switch (value.charAt(i)) {
        case '\\', ';', ',' -> text.append(value.charAt(i));
        case 'n', 'N' -> text.append('\n');
        default -> fail("an unknown escape");
      }
    }
    return text.toString();
  }

  private static Component components(List<String> lines) {
    Deque<Component> open = new ArrayDeque<>();
    open.push(new Component("", new ArrayList<>(), new ArrayList<>()));
    for (String line : lines) {
      int colon = line.indexOf(':');
      assertTrue(colon > 0, "a line without colon");
      String head = line.substring(0, colon);
      String value = line.substring(colon + 1);
      String name = head.split(";", 2)[0];
      assertTrue(name.matches("[A-Z0-9-]+"), "not a name");
      String parameters = head.substring(name.length());
      switch (name) {
        case "BEGIN" -> {
          assertTrue(CHILDREN.getOrDefault(open.peek().name(), Set.of()).contains(value), "nested");
          Component component = new Component(value, new ArrayList<>(), new ArrayList<>());
          open.peek().components().add(component);
          open.push(component);
        }
        case "END" -> assertEquals(open.pop().name(), value, "BEGIN and END");
        default -> {
          assertTrue(open.size() > 1, "a property outside any component");
          open.peek().properties().add(new Property(name, parameters, value));
        }
      }
    }
    assertEquals(1, open.size(), "a component that is not closed");
    assertEquals(1, open.peek().components().size(), "one calendar");
    return open.peek().components().getFirst();
  }

  private static void checkEvent(Component event) {
    Map<String, Integer> counts = new HashMap<>();
    event.properties().forEach(p -> counts.merge(p.name(), 1, Integer::sum));
    for (String required : List.of("UID", "DTSTAMP", "DTSTART")) {
      assertEquals(1, counts.get(required), required + ", §3.6.1");
    }
    assertTrue(counts.values().stream().allMatch(count -> count == 1), "a property twice");
    assertTrue(
        Set.of(
                "UID",
                "DTSTAMP",
                "DTSTART",
                "DTEND",
                "RRULE",
                "SUMMARY",
                "DESCRIPTION",
                "CATEGORIES")
            .containsAll(counts.keySet()),
        "an unexpected property");
    assertFalse(unescape(event.value("UID")).isBlank(), "§3.8.4.7");
    String stamp = event.value("DTSTAMP");
    assertTrue(stamp.endsWith("Z"), "§3.8.7.2: in UTC");
    LocalDateTime.parse(stamp.substring(0, stamp.length() - 1), DATE_TIME);

    Property start = event.all("DTSTART").getFirst();
    for (Property end : event.all("DTEND")) {
      assertEquals(start.parameters(), end.parameters(), "§3.8.2.2: the same type");
      assertTrue(time(end).isAfter(time(start)), "§3.8.2.2: later than the start");
    }
    time(start);
    event
        .all("RRULE")
        .forEach(rule ->
            assertTrue(
                rule.value()
                    .matches(
                        "FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(;INTERVAL=[1-9][0-9]*)?"
                            + "(;BYDAY=-?[1-4](SU|MO|TU|WE|TH|FR|SA))?(;BYMONTHDAY=[0-9,]+)?"
                            + "(;BYMONTH=[0-9,]+)?"
                            // Of the type of the start.
                            + "(;UNTIL=[0-9]{"
                            + (start.parameters().isEmpty() ? "8}T[0-9]{6" : "8")
                            + "})?"),
                "§3.3.10"));
    event.all("SUMMARY").forEach(p -> assertFalse(unescape(p.value()).isEmpty()));
    event.all("DESCRIPTION").forEach(p -> assertFalse(unescape(p.value()).isEmpty()));
    event.all("CATEGORIES").forEach(p -> values(p.value()));
    event.components().forEach(IcalendarRules::checkAlarm);
  }

  /** §3.6.6: an alarm that shows something has exactly these. */
  private static void checkAlarm(Component alarm) {
    assertEquals(
        List.of("ACTION", "DESCRIPTION", "TRIGGER"),
        alarm.properties().stream().map(Property::name).toList());
    assertEquals("DISPLAY", alarm.value("ACTION"));
    unescape(alarm.value("DESCRIPTION"));
    assertTrue(alarm.value("TRIGGER").matches("-PT[1-9][0-9]*M"), "§3.3.6");
  }

  private static void checkTimeZone(Component zone) {
    assertFalse(zone.value("TZID").isBlank());
    assertFalse(zone.components().isEmpty());
    for (Component part : zone.components()) {
      time(part.all("DTSTART").getFirst());
      assertTrue(part.value("TZOFFSETFROM").matches("[+-][0-9]{4}"));
      assertTrue(part.value("TZOFFSETTO").matches("[+-][0-9]{4}"));
    }
  }

  /** §3.3.4 and §3.3.5, first form: a date, or a local date and time without zone. */
  static LocalDateTime time(Property property) {
    if (property.parameters().equals(";VALUE=DATE")) {
      return LocalDate.parse(property.value(), DATE).atStartOfDay();
    }
    assertEquals("", property.parameters());
    return LocalDateTime.parse(property.value(), DATE_TIME);
  }

  /** Reads a list of texts, separated by the commas that are not escaped. */
  static List<String> values(String list) {
    List<String> values = new ArrayList<>();
    int start = 0;
    for (int i = 0; i <= list.length(); i++) {
      if (i == list.length() || list.charAt(i) == ',') {
        values.add(unescape(list.substring(start, i)));
        start = i + 1;
      } else if (list.charAt(i) == '\\') {
        i++;
      }
    }
    return values;
  }
}
