package orgami.app.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.property.SimpleBooleanProperty;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;

class PaletteItemTest {
  private static List<String> matching(String typed, String... titles) {
    return PaletteItem.matching(typed, Stream.of(titles).map(title -> item(title, true)).toList())
        .stream()
        .map(PaletteItem::title)
        .toList();
  }

  private static PaletteItem item(String title, boolean available) {
    return new PaletteItem(
        PaletteItem.Kind.ACTION,
        title,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        available,
        Optional.empty(),
        () -> {});
  }

  @Test
  void whatIsCloserToTheTextComesFirst() {
    assertEquals(
        List.of("Do It", "Redo Do", "Undo", "Day of Work"),
        matching("do", "Day of Work", "Undo", "Redo Do", "Do It", "Quit"));
    assertEquals(List.of("Show Day"), matching("shday", "Show Day", "Show Week"));
    assertEquals(
        List.of("Show the List", "Show or Hide Split"),
        matching("sh li", "Show or Hide Split", "Show the List"));
    assertEquals(List.of(), matching("yad", "Show Day"));
    assertEquals(List.of("Do", "Do It"), matching("do", "Do It", "Do"));
  }

  @Test
  void theActionsComeBeforeTheViewsHoweverTheyMatch() {
    PaletteItem view = PaletteItem.ofView("Do", Optional.of("x"), () -> {});
    assertEquals(
        List.of("Undo", "Do"),
        titles(PaletteItem.matching("do", List.of(view, item("Undo", true)))));
    assertEquals(
        List.of("Do", "Exit"),
        titles(PaletteItem.matching("x", List.of(item("Exit", true), view))));
  }

  @Test
  void whatIsTypedIsTheKeyOfAViewFirst() {
    List<PaletteItem> items =
        List.of(
            item("We", true),
            PaletteItem.ofView("Far", Optional.of("we"), () -> {}),
            PaletteItem.ofView("Near", Optional.of("w"), () -> {}),
            PaletteItem.ofView("Out", Optional.of("W"), () -> {}));
    assertEquals(List.of("Near", "We"), titles(PaletteItem.matching("w", items)));
    assertEquals(List.of("Far", "We"), titles(PaletteItem.matching("we", items)));
    assertEquals(List.of("Near", "Far"), titles(PaletteItem.withKey("w", items)));
    assertEquals(List.of("Out"), titles(PaletteItem.withKey("W", items)));
    assertEquals(4, PaletteItem.withKey("", items).size());
  }

  private static List<String> titles(List<PaletteItem> items) {
    return items.stream().map(PaletteItem::title).toList();
  }

  @Test
  void nothingTypedLeavesEverythingInOrder() {
    assertEquals(List.of("B", "A"), matching("", "B", "A"));
    assertEquals(List.of("B", "A"), matching(" … ", "B", "A"));
  }

  @Test
  void caseAccentsAndPunctuationDoNotMatter() {
    assertEquals(List.of("Définir l’échéance…"), matching("ECHEANCE", "Définir l’échéance…"));
    assertEquals(List.of("Définir l’échéance…"), matching("l'éch", "Définir l’échéance…"));
    assertEquals(List.of("Définir l’échéance…"), matching("defech", "Définir l’échéance…"));
  }

  @Test
  void amongEqualsWhatIsAvailableComesFirst() {
    assertEquals(
        List.of("Show B", "Show A"),
        PaletteItem.matching("show", List.of(item("Show A", false), item("Show B", true))).stream()
            .map(PaletteItem::title)
            .toList());
  }

  @Test
  void aCommandTellsWhyItIsDisabled() {
    Messages messages = Messages.load(Messages.Language.ENGLISH);
    Commands commands = new Commands(messages, Map.of());
    PaletteItem missing = PaletteItem.of(commands.get(CommandId.UNDO));
    assertFalse(missing.available());
    assertEquals(Optional.of("Not available in this version"), missing.reason());
    assertEquals(Shortcuts.parse("Cmd-Z"), missing.shortcut());

    SimpleBooleanProperty available = new SimpleBooleanProperty();
    commands.on(CommandId.UNDO, () -> {}, available, "Nothing to undo");
    assertEquals(
        Optional.of("Nothing to undo"), PaletteItem.of(commands.get(CommandId.UNDO)).reason());
    commands.on(CommandId.REDO, () -> {}, available);
    assertEquals(Optional.empty(), PaletteItem.of(commands.get(CommandId.REDO)).reason());
    available.set(true);
    PaletteItem there = PaletteItem.of(commands.get(CommandId.UNDO));
    assertTrue(there.available());
    assertEquals(Optional.empty(), there.reason());
  }
}
