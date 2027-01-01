package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** What there is to know of an event and of a reminder of the system. All of it is invented. */
@ExtendWith(HeadlessFx.class)
class EventPopoverTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);
  private static final String ABOUT =
      "An event of the calendar of the system. It is not in your files, and orgami does not change"
          + " it.";
  private static final String ABOUT_REMINDER =
      "A reminder of the system. It is not in your files, and orgami does not change it.";
  private static final String DAY = "Wednesday 11 March 2026";

  private static final SystemEvent MEETING =
      SystemEvent.timed(
          "Meeting",
          TODAY.atTime(10, 0),
          TODAY.atTime(11, 0),
          "Work",
          Optional.of("#1badf8"),
          Optional.of("Hall"));
  private static final SystemReminder SEEDS = SystemReminder.onDay("Buy seeds", TODAY, "Errands");

  private final List<URI> opened = new ArrayList<>();
  private Language language = Language.ENGLISH;
  private StackPane overlay;
  private Button beside;
  private Scene scene;
  private EventPopover popover;

  // --- Support ---------------------------------------------------------------

  private interface Maker {
    EventPopover make(Messages messages, StackPane overlay);
  }

  private void show(double width, double height, Maker maker) {
    HeadlessFx.run(() -> {
      beside = new Button("beside");
      StackPane.setAlignment(beside, Pos.TOP_LEFT);
      overlay = new StackPane(beside);
      overlay.getStyleClass().add("content-pane");
    });
    scene = Snapshots.show(overlay, width, height);
    HeadlessFx.run(() -> {
      popover = maker.make(Messages.load(language), overlay);
      popover.setLinkOpener(opened::add);
      popover.show(beside);
    });
    HeadlessFx.awaitLayout(scene);
  }

  private void show(SystemEvent event) {
    show(600, 600, (messages, over) -> new EventPopover(messages, over, event, TODAY));
  }

  private void show(SystemReminder reminder) {
    show(600, 600, (messages, over) -> new EventPopover(messages, over, reminder, TODAY));
  }

  private Stream<Node> all(Node node) {
    return node instanceof Parent parent && !(node instanceof Labeled)
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(this::all))
        : Stream.of(node);
  }

  /** The texts from the top, without the button. */
  private List<String> texts() {
    return HeadlessFx.call(() ->
        all(popover)
            .filter(node -> node instanceof Label || node instanceof Hyperlink)
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  private List<Node> nodes(String styleClass) {
    return HeadlessFx.call(
        () -> all(popover).filter(node -> node.getStyleClass().contains(styleClass)).toList());
  }

  private Optional<Hyperlink> link() {
    return HeadlessFx.call(() ->
        all(popover).filter(Hyperlink.class::isInstance).map(Hyperlink.class::cast).findFirst());
  }

  private String said() {
    return HeadlessFx.call(() -> popover.lookup(".date-card").getAccessibleText());
  }

  private static String lines(int count) {
    return IntStream.rangeClosed(1, count)
        .mapToObj(number -> "line " + number)
        .collect(Collectors.joining("\n"));
  }

  // --- An event ----------------------------------------------------------------

  @Test
  void anEventWithoutMoreIsWhatItWas() {
    show(MEETING);
    assertEquals(
        List.of("Meeting", DAY + " 10:00–11:00", "Place: Hall", "Calendar: Work", ABOUT), texts());
    assertEquals(
        "Meeting, " + DAY + " 10:00–11:00, Hall, event of the calendar “Work”, not in your files",
        said());
    assertEquals(List.of(), nodes("calendar-dot"));
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(() -> popover.isOpen()));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(HeadlessFx.call(() -> popover.isOpen()));
  }

  @Test
  void anEventHasItsAccountItsNotesAndItsAddress() {
    show(
        MEETING
            .withAccount(Optional.of("Office"))
            .withNotes(Optional.of("Bring the plans.\n\nAnd a pen.\n"))
            .withAddress(Optional.of("https://example.org/room?id=1")));
    assertEquals(
        List.of(
            "Meeting",
            DAY + " 10:00–11:00",
            "Place: Hall",
            "Calendar: Work (Office)",
            "Bring the plans.\n\nAnd a pen.",
            "https://example.org/room?id=1",
            ABOUT),
        texts());
    for (String part : List.of("Work (Office)", "Bring the plans.", "https://example.org/room")) {
      assertTrue(said().contains(part), part);
    }
    assertEquals(
        said(), HeadlessFx.call(() -> scene.getFocusOwner().getAccessibleHelp()), "on the button");
  }

  @ParameterizedTest
  @ValueSource(ints = {12, 13, 400})
  void theNotesHaveTwelveLinesAtMost(int count) {
    show(MEETING.withNotes(Optional.of(lines(count))));
    assertEquals(count == 12 ? lines(12) : lines(12) + "\n…", texts().get(4));
  }

  /** A paragraph is one line of the notes and many on the screen. */
  @Test
  void aLongParagraphIsNoHigherThanThat() {
    show(MEETING.withNotes(Optional.of(lines(13))));
    double most =
        HeadlessFx.call(() -> popover.lookup(".event-notes").getLayoutBounds().getHeight());
    Label all = HeadlessFx.call(() -> (Label) popover.lookup(".event-notes"));
    assertFalse(
        HeadlessFx.call(all::isTextTruncated), "the twelve lines and the sign are in sight");
    show(MEETING.withNotes(Optional.of("word ".repeat(1500))));
    Label notes = HeadlessFx.call(() -> (Label) popover.lookup(".event-notes"));
    double height = HeadlessFx.call(() -> notes.getLayoutBounds().getHeight());
    assertTrue(height > most / 2 && height <= most + 1, height + " of " + most);
    assertTrue(HeadlessFx.call(notes::isTextTruncated), "the text says that there is more");
  }

  /** In a low window the notes give way and the button stays. */
  @Test
  void theButtonIsInSightInALowWindow() {
    show(
        600,
        300,
        (messages, over) ->
            new EventPopover(messages, over, MEETING.withNotes(Optional.of(lines(40))), TODAY));
    double bottom =
        HeadlessFx.call(() -> {
          Node button = scene.getFocusOwner();
          return button.localToScene(button.getLayoutBounds()).getMaxY();
        });
    assertTrue(bottom < 300, "" + bottom);
  }

  // --- The address ----------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {"https://example.org/a", "http://example.org/", "HTTPS://example.org/a%20b"})
  void anAddressOfTheWebIsOpened(String address) {
    show(MEETING.withAddress(Optional.of(address)));
    HeadlessFx.click(link().orElseThrow());
    URI expected = URI.create(address.replace("HTTPS", "https"));
    assertEquals(List.of(expected), opened);
    assertTrue(HeadlessFx.call(() -> popover.isOpen()));
    opened.clear();

    // The keyboard goes from the button to it and back.
    HeadlessFx.run(() -> popover.close());
    HeadlessFx.run(() -> popover.show(beside));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.TAB);
    assertEquals(link().orElseThrow(), HeadlessFx.call(scene::getFocusOwner));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.type(KeyCode.SPACE);
    assertEquals(List.of(expected, expected), opened);
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(() -> scene.getFocusOwner() instanceof Button));
    HeadlessFx.type(KeyCode.ENTER);
    assertFalse(HeadlessFx.call(() -> popover.isOpen()));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "javascript:alert(1)",
        "file:///etc/hosts",
        "mailto:ada@example.org",
        "https:",
        "https://good.example@other.example/",
        "the blue door",
        "ftp://example.org/a",
      })
  void anyOtherAddressIsAText(String address) {
    for (boolean reminder : new boolean[] {false, true}) {
      if (reminder) {
        show(SEEDS.withAddress(Optional.of(address)));
      } else {
        show(MEETING.withAddress(Optional.of(address)));
      }
      assertEquals(Optional.empty(), link());
      Node text =
          HeadlessFx.call(() ->
              all(popover)
                  .filter(node -> node instanceof Label label && label.getText().equals(address))
                  .findFirst()
                  .orElseThrow());
      HeadlessFx.click(text);
      HeadlessFx.type(KeyCode.SPACE);
      assertEquals(List.of(), opened);
    }
  }

  // --- A reminder -----------------------------------------------------------------

  @Test
  void aReminderHasOnlyWhatIsKnownOfIt() {
    show(SystemReminder.undated("Paint the gate", "House"));
    assertEquals(List.of("Paint the gate", "List: House", ABOUT_REMINDER), texts());
    assertEquals("Paint the gate, reminder of the system, list “House”, not in your files", said());
    show(SystemReminder.undated("", "House"));
    assertEquals("Untitled system reminder", texts().getFirst());
  }

  @Test
  void aReminderSaysAllThatItHas() {
    show(
        SystemReminder.at("Call the plumber", TODAY.minusDays(1).atTime(14, 0), "House")
            .withAccount(Optional.of("Home"))
            .withPriority(Priority.HIGH)
            .withNotes(Optional.of(lines(14)))
            .withAddress(Optional.of("https://example.org/p"))
            .withDone(Optional.of(TODAY)));
    assertEquals(
        List.of(
            "Call the plumber",
            "Tuesday 10 March 2026 14:00",
            "List: House (Home)",
            "Priority: high",
            lines(12) + "\n…",
            "https://example.org/p",
            "Done on " + DAY,
            ABOUT_REMINDER),
        texts());
    for (String part : List.of("House (Home)", "Priority: high", "line 12", "Done on " + DAY)) {
      assertTrue(said().contains(part), part);
    }
    HeadlessFx.click(link().orElseThrow());
    assertEquals(List.of(URI.create("https://example.org/p")), opened);

    show(SEEDS.withDone(Optional.empty()));
    assertEquals(List.of("Buy seeds", DAY, "List: Errands", "Done", ABOUT_REMINDER), texts());
  }

  @Test
  void thePriorityIsAWordInBothLanguages() {
    List<String> words = new ArrayList<>();
    for (Language one : Language.values()) {
      language = one;
      for (Priority priority : List.of(Priority.HIGH, Priority.MEDIUM, Priority.LOW)) {
        show(SEEDS.withPriority(priority));
        words.add(texts().get(3).replace('\u00a0', ' ').replaceFirst(".*: ?", "").strip());
      }
    }
    assertTrue(
        words.containsAll(List.of("high", "medium", "low", "haute", "moyenne", "basse")),
        words.toString());
  }

  // --- Several calendars -------------------------------------------------------------

  private static final List<FoundIn> OTHERS =
      List.of(
          new FoundIn("Home", Optional.of("Cloud"), Optional.of("#ff2968")),
          new FoundIn("Club", Optional.empty(), Optional.of("#63da38")),
          new FoundIn("Team", Optional.of("Office"), Optional.empty()));

  @ParameterizedTest
  @ValueSource(ints = {2, 4})
  void eachCalendarHasALineWithItsColour(int count) {
    List<FoundIn> also = OTHERS.subList(0, count - 1);
    List<String> names = List.of("Work", "Home (Cloud)", "Club", "Team (Office)").subList(0, count);

    show(MEETING.withAlso(also));
    assertEquals(
        names.stream().map(name -> "Calendar: " + name).toList(), texts().subList(3, 3 + count));
    assertColours(nodes("calendar-dot"), count, "#1badf8");
    assertTrue(said().contains(count == 2 ? "“Work” and “Home”" : "“Club” and “Team”"), said());

    show(
        SystemReminder.onDay("Buy seeds", TODAY, "Work")
            .withColor(Optional.of("#cc73e1"))
            .withAlso(also));
    assertEquals(
        names.stream().map(name -> "List: " + name).toList(), texts().subList(2, 2 + count));
    assertColours(nodes("reminder-mark"), count, "#cc73e1");
  }

  private void assertColours(List<Node> signs, int count, String first) {
    List<String> colours = List.of(first, "#ff2968", "#63da38", "").subList(0, count);
    assertEquals(count, signs.size());
    for (int i = 0; i < count; i++) {
      String style = signs.get(i).getStyle();
      assertTrue(
          colours.get(i).isEmpty() ? style.isEmpty() : style.contains(colours.get(i)),
          i + " " + style);
    }
  }

  // --- Images -----------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language words) {
    language = words;
    boolean french = words == Language.FRENCH;
    String name = "system-popover-" + (french ? "fr-" : "en-");
    String notes =
        french
            ? "Apporter les plans et la liste des questions.\nLa salle est au deuxième étage, au"
                + " fond du couloir."
            : "Bring the plans and the list of questions.\nThe room is on the second floor, at"
                + " the end of the corridor.";
    SystemEvent event =
        SystemEvent.timed(
                french ? "Réunion du jardin" : "Meeting about the garden",
                TODAY.atTime(10, 0),
                TODAY.atTime(11, 0),
                french ? "Maison" : "Home",
                Optional.of("#1badf8"),
                Optional.of(french ? "Salle des fêtes" : "Village hall"))
            .withAccount(Optional.of(french ? "Nuage" : "Cloud"))
            .withNotes(Optional.of(notes))
            .withAddress(Optional.of("https://example.org/garden/meeting?room=2"));
    SystemReminder reminder =
        SystemReminder.at(
                french ? "Appeler le plombier" : "Call the plumber",
                TODAY.atTime(14, 0),
                french ? "Courses" : "Errands")
            .withColor(Optional.of("#ff2968"))
            .withAccount(Optional.of(french ? "Nuage" : "Cloud"))
            .withPriority(Priority.HIGH)
            .withNotes(Optional.of(notes))
            .withAddress(Optional.of("https://example.org/plumber"));
    List<FoundIn> also =
        List.of(
            new FoundIn(
                french ? "Travail" : "Work",
                Optional.of(french ? "Bureau" : "Office"),
                Optional.of("#cc73e1")),
            new FoundIn(french ? "Voisins" : "Neighbours", Optional.empty(), Optional.empty()));
    image(name + "event", event);
    image(name + "event-several", event.withAlso(also));
    image(name + "event-long", event.withNotes(Optional.of((notes + "\n").repeat(9))));
    image(name + "reminder", reminder);
    image(name + "reminder-several-done", reminder.withAlso(also).withDone(Optional.of(TODAY)));
  }

  private void image(String name, SystemEvent event) {
    show(460, 560, (messages, over) -> new EventPopover(messages, over, event, TODAY));
    Snapshots.save(name, scene);
    audit(name);
  }

  private void image(String name, SystemReminder reminder) {
    show(460, 560, (messages, over) -> new EventPopover(messages, over, reminder, TODAY));
    Snapshots.save(name, scene);
    audit(name);
  }

  private void audit(String name) {
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> audit.readNames(name, popover));
    audit.measure(name, scene, () -> popover);
    AccessibilityBaseline.check(name, audit);
  }
}
