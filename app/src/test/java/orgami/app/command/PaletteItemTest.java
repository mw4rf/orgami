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
    return new PaletteItem(title, Optional.empty(), available, Optional.empty(), () -> {});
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
