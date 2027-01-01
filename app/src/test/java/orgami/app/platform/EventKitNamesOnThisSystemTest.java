package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import orgami.app.platform.EventKit.Entity;

/**
 * Whether the system that this runs on knows each name of {@link EventKitNames} (DEC-052). It is
 * the only test that runs native code of orgami, and only when it is asked for: {@code
 * -Porgami.native.names=ask}.
 *
 * <p>It makes no store, asks the user nothing and reads no calendar: {@code SAFETY.md} §10 says
 * what it may do, and {@code NativeNamesGuardTest} holds the list of all that it names. It prints
 * the numbers of rows and the two states of the permission, and nothing else.
 */
@EnabledOnOs(OS.MAC)
@EnabledIfSystemProperty(named = "orgami.native.names", matches = "ask")
class EventKitNamesOnThisSystemTest {
  @Test
  void theSystemKnowsEachName() {
    MacEventKit kit = new MacEventKit();
    // It loads EventKit, without which its classes do not exist.
    List<EventKitNames> production = kit.missingWithoutStore();

    List<Integer> classes = new ArrayList<>();
    List<Integer> classMethods = new ArrayList<>();
    List<Integer> instanceMethods = new ArrayList<>();
    for (EventKitNames row : EventKitNames.values()) {
      if (!MacRuntime.hasClass(row.owner())) {
        classes.add(row.number());
      } else if (row.ofClass()) {
        if (!MacRuntime.hasClassMethod(MacRuntime.classNamed(row.owner()), row.selector())) {
          classMethods.add(row.number());
        }
      } else if (!MacRuntime.hasInstanceMethod(
          MacRuntime.classNamed(row.owner()), row.selector())) {
        instanceMethods.add(row.number());
      }
    }
    // Names that nobody has: the system can also say no.
    List<Boolean> controls =
        List.of(
            MacRuntime.hasClass("OrgamiNoSuchClass"),
            MacRuntime.hasClassMethod(
                MacRuntime.classNamed("EKEventStore"), "orgamiNoSuchClassMethod"),
            MacRuntime.hasInstanceMethod(MacRuntime.classNamed("EKEvent"), "orgamiNoSuchMethod:"));
    long unknown = controls.stream().filter(known -> !known).count();
    long events = kit.status(Entity.EVENTS);
    long reminders = kit.status(Entity.REMINDERS);

    System.out.println(
        "names: rows="
            + EventKitNames.values().length
            + " classes="
            + classes
            + " classMethods="
            + classMethods
            + " instanceMethods="
            + instanceMethods
            + " controls="
            + unknown
            + " events="
            + events
            + " reminders="
            + reminders);

    assertAll(
        () -> assertEquals(List.of(), production.stream().map(EventKitNames::number).toList()),
        () -> assertEquals(List.of(), classes),
        () -> assertEquals(List.of(), classMethods),
        // An object may answer what its class does not: look at the headers before the table.
        () -> assertEquals(List.of(), instanceMethods),
        () -> assertEquals(3, unknown),
        () -> assertTrue(events >= 0 && events <= 4),
        () -> assertTrue(reminders >= 0 && reminders <= 4));
  }
}
