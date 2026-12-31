package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.platform.SystemNotifications.Note;
import orgami.app.platform.SystemNotifications.State;

/** What is asked of the notifications of macOS, without the system: nothing native is called. */
class MacNotificationsTest {
  private final List<String> calls = new ArrayList<>();
  private final List<String> clicks = new ArrayList<>();
  private Optional<String> path = Optional.of("/Applications/orgami.app");
  private Optional<String> identifier = Optional.of("org.example.orgami");
  private long status = 2;
  private long afterAsking = 2;
  private boolean answers = true;
  private boolean takes = true;
  private boolean removes = true;
  private BiConsumer<String, String> answered = (_, _) -> {};

  private final MacNotifications system =
      new MacNotifications(
          new UserNotifications() {
            @Override
            public Optional<String> bundlePath() {
              return path;
            }

            @Override
            public Optional<String> bundleIdentifier() {
              return identifier;
            }

            @Override
            public long status() {
              calls.add("status");
              return status;
            }

            @Override
            public boolean ask(Duration limit) {
              calls.add("ask");
              status = afterAsking;
              return answers;
            }

            @Override
            public void watch(BiConsumer<String, String> told) {
              calls.add("watch");
              answered = told;
            }

            @Override
            public boolean post(Note note) {
              calls.add("post " + note.key());
              return takes;
            }

            @Override
            public void remove(String key) {
              calls.add("remove " + key);
            }

            @Override
            public void removeAll() {
              calls.add("remove all");
              if (!removes) {
                throw new IllegalStateException("made by the test");
              }
            }

            @Override
            public void close() {
              calls.add("close");
            }
          });

  MacNotificationsTest() {
    system.setOnClick(clicks::add);
  }

  /** The first call outside a bundle ends the process: there must be none. */
  @ParameterizedTest
  @CsvSource({
    ", ",
    "/Library/Java/jdk/bin, net.java.openjdk.java",
    "/Applications/orgami.app, ",
    "/Applications/orgami.app, ' '",
    "/Applications/orgami.app/Contents, org.example.orgami",
  })
  void outsideABundleNothingIsCalled(String where, String who) {
    path = Optional.ofNullable(where);
    identifier = Optional.ofNullable(who);
    assertEquals(State.NOT_PACKAGED, system.open(true));
    system.remove("a");
    system.close();
    assertEquals(List.of(), calls);
  }

  @ParameterizedTest
  @CsvSource({
    "-1, REFUSED",
    "0, NOT_ASKED",
    "1, REFUSED",
    "2, ALLOWED",
    "3, ALLOWED",
    "4, REFUSED",
    "4294967298, REFUSED"
  })
  void theStatusHasAMeaning(long number, State state) {
    status = number;
    assertEquals(state, system.open(false));
    assertFalse(calls.contains("ask"));
  }

  @Test
  void theUserIsAskedOnlyWhenThatIsWanted() {
    status = 0;
    assertEquals(State.NOT_ASKED, system.open(false));
    assertEquals(List.of("status"), calls);
    assertEquals(State.ALLOWED, system.open(true));
    assertEquals(List.of("status", "status", "ask", "status", "watch", "remove all"), calls);
    // Nobody is asked twice, and what is open stays so.
    calls.clear();
    assertEquals(State.ALLOWED, system.open(true));
    assertEquals(List.of("status"), calls);
  }

  /** So it may be for an application that is not signed. */
  @Test
  void anAnswerThatTheSystemDoesNotKeepIsARefusal() {
    status = 0;
    afterAsking = 0;
    assertEquals(State.REFUSED, system.open(true));
    assertEquals(State.REFUSED, system.open(false));
    // No answer in time is none.
    answers = false;
    assertEquals(State.NOT_ASKED, system.open(true));
  }

  @Test
  void onlyAClickOnANotificationItselfIsTold() {
    system.open(false);
    answered.accept(MacNotifications.CLICK, "k");
    answered.accept("com.apple.UNNotificationDismissActionIdentifier", "l");
    assertEquals(List.of("k"), clicks);
    system.close();
    answered.accept(MacNotifications.CLICK, "k");
    assertEquals(List.of("k"), clicks);
  }

  @Test
  void theEndTakesThemAway() {
    system.open(false);
    system.post(new Note("k", "Title", "Body", true));
    system.remove("k");
    calls.clear();
    system.close();
    system.close();
    assertEquals(List.of("remove all", "close"), calls);
  }

  @Test
  void whatFailsHalfwayIsLetGoOfAllTheSame() {
    removes = false;
    assertThrows(IllegalStateException.class, () -> system.open(false));
    calls.clear();
    assertThrows(IllegalStateException.class, system::close);
    assertEquals(List.of("remove all", "close"), calls);
  }

  @Test
  void aNotificationThatIsNotTakenIsAFailureWithoutItsText() {
    takes = false;
    system.open(false);
    Note note = new Note("k", "secret", "secret", true);
    var failure = assertThrows(IllegalStateException.class, () -> system.post(note));
    assertFalse((failure + " " + note).contains("secret"));
  }
}
