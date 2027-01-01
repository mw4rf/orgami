package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Each name that the calendar of macOS sends is declared by Apple, as it is spelled: no test and no
 * agent can send one. It reads the headers of the system's developer tools, where they are.
 */
class EventKitHeadersTest {
  private static final Path SDK = Path.of("/Library/Developer/CommandLineTools/SDKs/MacOSX.sdk");

  private static Path framework(String name) {
    return SDK.resolve("System/Library/Frameworks/" + name + ".framework/Headers");
  }

  private static AppleHeaders sdk() throws IOException {
    List<Path> directories =
        Stream.concat(
                Stream.of("EventKit", "Foundation", "AppKit").map(EventKitHeadersTest::framework),
                Stream.of(SDK.resolve("usr/include/objc")))
            .toList();
    assumeTrue(
        directories.stream().allMatch(Files::isDirectory),
        "no headers of the macOS SDK on this machine: the names are not checked here");
    return AppleHeaders.in(directories);
  }

  @Test
  void eachNameIsDeclaredByItsClassOrOneItInheritsFrom() throws IOException {
    AppleHeaders headers = sdk();
    assertEquals(
        List.of(),
        Arrays.stream(EventKitNames.values())
            .filter(row -> !headers.declares(row.owner(), row.selector(), row.ofClass()))
            .toList());
  }

  @ParameterizedTest
  @CsvSource({
    "EKEvent, startDates, false",
    "EKEvent, allDay, false",
    "EKEvent, url, false",
    "EKReminder, completed, false",
    "EKReminder, dueDate, false",
    // Declared, but not for that class, or not for an instance.
    "EKCalendar, startDate, false",
    "EKCalendarItem, startDate, false",
    "EKEventStore, authorizationStatusForEntityType:, false",
    "EKEventStore, calendarsForEntityType, false",
    "NSDate, timeIntervalSince1970, true",
    "EKNothing, title, false",
  })
  void aWrongNameIsFound(String type, String selector, boolean ofClass) throws IOException {
    assertFalse(sdk().declares(type, selector, ofClass));
  }

  /** It is a variable of the framework, and the one name that is not a message. */
  @Test
  void theNotificationIsDeclared() throws IOException {
    sdk();
    String header =
        Files.readString(
            framework("EventKit").resolve("EKEventStore.h"), StandardCharsets.ISO_8859_1);
    assertTrue(header.contains("NSString *const EKEventStoreChangedNotification "));
    assertTrue(
        Files.readString(Path.of("src/main/java/orgami/app/platform/MacEventKit.java"))
            .contains("\"EKEventStoreChangedNotification\""));
  }

  @Test
  void theFormsOfAHeaderAreRead() {
    AppleHeaders headers = new AppleHeaders();
    headers.read(
        """
        #define NOTHING(x) \\
          - (void)defined;
        @class Later;
        /* - (void)inAComment; */
        NS_SWIFT_NAME("a // b")
        @interface Base<__covariant Type> : Root <Copying, Coding>
        - (void)plain;
        -(Type)at:(Number)index DEPRECATED_MARK("use other: instead", macos(10.0, 14.0));
        - (void)first:(id)a second:(void (^)(BOOL granted, Fault * __nullable fault))b
            third:(nullable Array<Type> *)c API_AVAILABLE(macos(14.0), ios(17.0));
        + (instancetype)made;
        // - (void)inALine;
        @property (readonly) const char *UTF8Text MARK_OF_POINTER; // a text
        @property(nonatomic, getter=isWhole) BOOL whole;
        @property (class, readonly) Base *shared AVAILABLE_SINCE(macos(10.5));
        @property(nullable, copy)     Address      *URL  SINCE_VERSION(10_8, 5_0);
        @property int bare;
        @end
        @interface Base (More)
        - (Number)added;
        @end
        @interface Child : Base
        @end
        @protocol Only
        - (void)ofAProtocol;
        @end
        """);

    for (String selector :
        List.of("plain", "at:", "first:second:third:", "UTF8Text", "isWhole", "URL", "bare")) {
      assertTrue(headers.declares("Base", selector, false), selector);
      assertTrue(headers.declares("Child", selector, false), selector);
      assertFalse(headers.declares("Base", selector, true), selector);
      assertFalse(headers.declares("Root", selector, false), selector);
    }
    assertTrue(headers.declares("Child", "added", false));
    assertTrue(headers.declares("Child", "made", true));
    assertTrue(headers.declares("Child", "shared", true));
    for (String selector :
        List.of(
            "at",
            "first:",
            "whole",
            "shared",
            "made",
            "defined",
            "inAComment",
            "inALine",
            "MARK_OF_POINTER",
            "ofAProtocol")) {
      assertFalse(headers.declares("Child", selector, false), selector);
    }
  }
}
