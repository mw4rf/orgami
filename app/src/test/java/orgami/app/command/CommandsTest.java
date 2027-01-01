package orgami.app.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.platform.OperatingSystem.MACOS;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Commands.ShortcutProblem;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;

class CommandsTest {
  private static final Messages MESSAGES = Messages.load(Messages.Language.ENGLISH);

  /** Those to which plan/UI.md §12 gives none. */
  private static final Set<CommandId> WITHOUT_SHORTCUT =
      Set.of(
          CommandId.SEARCH_ALL,
          CommandId.SEARCH_AGENDA,
          CommandId.SEARCH_TASKS,
          CommandId.SEARCH_NOTES,
          CommandId.SEARCH_LINKS,
          CommandId.SEARCH_PAST,
          CommandId.SEARCH_JOURNAL,
          CommandId.MARK_DONE_STOP_REPEATING,
          CommandId.SET_STATE,
          CommandId.SET_PRIORITY,
          CommandId.SET_PROPERTY,
          CommandId.EXPORT_SETTINGS,
          CommandId.IMPORT_SETTINGS,
          CommandId.EDIT_DAY_PROPERTIES,
          CommandId.REMOVE_SCHEDULED,
          CommandId.REMOVE_DEADLINE,
          CommandId.MOVE_OVERDUE_TO_TODAY,
          CommandId.CARRY_OVER_OPEN_TASKS,
          CommandId.RENAME_TAG,
          CommandId.MERGE_TAG,
          CommandId.REMOVE_TAG,
          CommandId.RENAME_KEYWORD,
          CommandId.ADD_NOTE,
          CommandId.CLOCK_IN,
          CommandId.CLOCK_OUT,
          CommandId.CLOCK_CANCEL,
          CommandId.COPY_DIAGNOSTICS,
          CommandId.CHECK_CALENDARS,
          CommandId.ABOUT,
          CommandId.SHOW_DIAGNOSTICS,
          CommandId.SHOW_LAST_CHANGE,
          CommandId.SHOW_BACKUPS,
          CommandId.NEW_NOTE_HERE,
          CommandId.NEW_FOLDER,
          CommandId.RENAME_FILE,
          CommandId.MOVE_FILE,
          CommandId.TRASH_FILE,
          CommandId.REVEAL_FILE,
          CommandId.SHOW_TRASH,
          CommandId.SHOW_DELETED_NOTES,
          CommandId.GO_TO_NAMED_VERSION,
          CommandId.LAYOUT_JOURNAL,
          CommandId.LAYOUT_PANES,
          CommandId.LAYOUT_FOCUS,
          CommandId.LAYOUT_PLANNER,
          CommandId.LAYOUT_STRIP,
          CommandId.PIN,
          CommandId.UNPIN,
          CommandId.MOVE_PIN_UP,
          CommandId.MOVE_PIN_DOWN,
          CommandId.ONLY_TAG,
          CommandId.ADD_TAG,
          CommandId.LEAVE_OUT_TAG,
          CommandId.MAKE_TASK,
          CommandId.TOGGLE_ITEM,
          CommandId.MAKE_CHECKBOX,
          CommandId.INSERT_TIME,
          CommandId.INSERT_DRAWER,
          CommandId.INSERT_PROPERTIES,
          CommandId.INSERT_ROW,
          CommandId.DELETE_ROW,
          CommandId.INSERT_COLUMN,
          CommandId.DELETE_COLUMN,
          CommandId.INSERT_RULE,
          CommandId.REFILE,
          CommandId.REFILE_TO_FILE,
          CommandId.ARCHIVE,
          CommandId.TOGGLE_ARCHIVE_TAG,
          CommandId.TOGGLE_ORDERED,
          CommandId.MOVE_UP,
          CommandId.MOVE_DOWN,
          CommandId.PROMOTE,
          CommandId.DEMOTE,
          CommandId.DELETE_ENTRY,
          CommandId.OPEN_WEEKLY_NOTE,
          CommandId.OPEN_MONTHLY_NOTE,
          CommandId.OPEN_YEARLY_NOTE,
          CommandId.SHOW_THREE_DAYS,
          CommandId.FILTER_BY_KEYWORD,
          CommandId.FILTER_BY_TAG,
          CommandId.FILTER_BY_TEXT,
          CommandId.SHOW_LAST_LIST,
          CommandId.SHOW_LINK_MAP,
          CommandId.SHOW_CHANGES_SINCE,
          CommandId.NEXT_CHANGE,
          CommandId.PREVIOUS_CHANGE,
          CommandId.RESTORE_VERSION,
          CommandId.RESTORE_ENTRY,
          CommandId.TAKE_BACK_PASSAGE,
          CommandId.SHOW_ENTRY_HISTORY,
          CommandId.TOGGLE_TEXT_AGE,
          CommandId.TOGGLE_CLOSED_ENTRIES,
          CommandId.TOGGLE_ENTRIES_COLUMN,
          CommandId.CALENDARS,
          CommandId.TOGGLE_IMAGES,
          CommandId.ZOOM_IN,
          CommandId.ZOOM_OUT,
          CommandId.RESET_ZOOM,
          CommandId.GO_TO_DATE,
          CommandId.SHOW_SMALL_MONTH,
          CommandId.TOGGLE_JOURNAL_HOURS,
          CommandId.SHOW_JOURNAL_DAY,
          CommandId.SHOW_JOURNAL_WEEK,
          CommandId.SHOW_JOURNAL_MONTH,
          CommandId.SHOW_JOURNAL_YEAR,
          CommandId.SHOW_JOURNAL_ALL,
          CommandId.PLACE_BACK,
          CommandId.PLACE_FORWARD,
          CommandId.SHOW_JOURNAL,
          CommandId.SHOW_AGENDA,
          CommandId.SHOW_WIKI);

  @Test
  void everyCommandIsThereDisabledWithAShortcutOfItsOwn() {
    Commands commands = new Commands(MESSAGES, Map.of());
    Set<KeyCombination> shortcuts = new HashSet<>();

    assertEquals(CommandId.values().length, commands.all().size());
    for (Command command : commands.all()) {
      assertTrue(command.disabled().get(), command.id().action());
      // The one optional command that is a view has the shortcut that follows those of the others.
      boolean isRare = command.id().isOptional() && command.id() != CommandId.SHOW_DAY_NOTE;
      if (WITHOUT_SHORTCUT.contains(command.id()) || isRare) {
        assertEquals(Optional.empty(), command.shortcut());
      } else {
        assertTrue(shortcuts.add(command.shortcut().orElseThrow()), command.id().action());
      }
      assertEquals(Optional.of(command.id()), CommandId.of(command.id().action()));
    }
  }

  /** Control with Alt is AltGr, which writes characters, and desktops take it with the arrows. */
  @ParameterizedTest
  @EnumSource(names = "MACOS", mode = EnumSource.Mode.EXCLUDE)
  void elsewhereNoShortcutIsControlWithAltAndNoneIsLost(OperatingSystem system) {
    Commands commands = new Commands(MESSAGES, Map.of(), system);
    Set<KeyCombination> shortcuts = new HashSet<>();
    for (Command command : commands.all()) {
      String written = command.id().defaultShortcut(system);
      assertEquals(
          command.id().defaultShortcut(OperatingSystem.MACOS).isEmpty(),
          command.shortcut().isEmpty(),
          written);
      command
          .shortcut()
          .ifPresent(keys -> {
            assertTrue(shortcuts.add(keys), written);
            assertEquals(KeyCombination.ModifierValue.UP, keys.getAlt(), written);
          });
    }
    assertEquals("Exit", commands.get(CommandId.QUIT).title());
    assertEquals("Quit", new Commands(MESSAGES, Map.of(), MACOS).get(CommandId.QUIT).title());
  }

  /** Two names of one key would else be two shortcuts, of which one never works. */
  @Test
  void whereControlIsTheShortcutKeyBothNamesAreOne() {
    Map<String, String> chosen = Map.of("capture", "Ctrl-F");
    Commands linux = new Commands(MESSAGES, chosen, OperatingSystem.LINUX);
    assertEquals(Shortcuts.parse("Cmd-F", MACOS), linux.get(CommandId.CAPTURE).shortcut());
    assertEquals(Optional.empty(), linux.get(CommandId.SEARCH).shortcut());

    Commands mac = new Commands(MESSAGES, chosen, MACOS);
    assertEquals(Shortcuts.parse("Cmd-F", MACOS), mac.get(CommandId.SEARCH).shortcut());
    assertEquals(Optional.empty(), Shortcuts.parse("Ctrl-Cmd-F", OperatingSystem.WINDOWS));
    assertTrue(Shortcuts.parse("Ctrl-Cmd-F", MACOS).isPresent());
  }

  @Test
  void anOptionalCommandRunsOnlyWhileItIsThere() {
    Commands commands = new Commands(MESSAGES, Map.of());
    Command command = commands.get(CommandId.SYNC);
    AtomicInteger runs = new AtomicInteger();
    SimpleBooleanProperty there = new SimpleBooleanProperty(false);

    commands.on(CommandId.SYNC, runs::incrementAndGet);
    assertFalse(command.present().get());
    command.run();
    commands.presentWhile(CommandId.SYNC, there);
    command.run();
    assertEquals(0, runs.get());
    there.set(true);
    assertTrue(command.present().get());
    command.run();
    assertEquals(1, runs.get());
    assertThrows(
        IllegalArgumentException.class, () -> commands.presentWhile(CommandId.UNDO, there));
  }

  @Test
  void aCommandRunsWhileItIsAvailable() {
    Commands commands = new Commands(MESSAGES, Map.of());
    Command command = commands.get(CommandId.UNDO);
    AtomicInteger runs = new AtomicInteger();
    SimpleBooleanProperty available = new SimpleBooleanProperty(false);

    command.run();
    commands.on(CommandId.UNDO, runs::incrementAndGet, available);
    command.run();
    assertEquals(0, runs.get());

    available.set(true);
    assertFalse(command.disabled().get());
    command.run();
    assertEquals(1, runs.get());
  }

  @Test
  void aRefusalComesBeforeAnyOtherReason() {
    Commands commands = new Commands(MESSAGES, Map.of());
    Command command = commands.get(CommandId.UNDO);
    SimpleBooleanProperty available = new SimpleBooleanProperty(true);
    SimpleBooleanProperty refused = new SimpleBooleanProperty(false);
    // In any order: they are not of the same part of the window.
    commands.refuseWhile(CommandId.UNDO, refused, "not here");
    assertTrue(command.disabled().get(), "it has no action yet");
    commands.on(CommandId.UNDO, () -> {}, available, "not now");
    assertFalse(command.disabled().get());

    refused.set(true);
    assertTrue(command.disabled().get());
    assertEquals(Optional.of("not here"), command.disabledReason());
    available.set(false);
    assertEquals(Optional.of("not here"), command.disabledReason());
    refused.set(false);
    assertEquals(Optional.of("not now"), command.disabledReason());
  }

  /** The planner and the strip refuse the same command, each for its own reason. */
  @Test
  void severalPartsCanRefuseOneCommand() {
    Commands commands = new Commands(MESSAGES, Map.of());
    Command command = commands.get(CommandId.UNDO);
    SimpleBooleanProperty first = new SimpleBooleanProperty(false);
    SimpleBooleanProperty second = new SimpleBooleanProperty(false);
    commands.on(CommandId.UNDO, () -> {}, new SimpleBooleanProperty(true), "not now");
    commands.refuseWhile(CommandId.UNDO, first, "first");
    commands.refuseWhile(CommandId.UNDO, second, "second");
    assertFalse(command.disabled().get());

    second.set(true);
    assertTrue(command.disabled().get());
    assertEquals(Optional.of("second"), command.disabledReason());
    first.set(true);
    assertEquals(Optional.of("first"), command.disabledReason());
    second.set(false);
    assertEquals(Optional.of("first"), command.disabledReason());
    first.set(false);
    assertFalse(command.disabled().get());
  }

  @Test
  void preferencesReplaceShortcutsAndTheirMistakesAreReported() {
    Map<String, String> chosen = new LinkedHashMap<>();
    chosen.put("capture", "Cmd-Z");
    chosen.put("palette", "");
    chosen.put("no-such-action", "Cmd-J");
    chosen.put("search", "Hyper-J");
    chosen.put("redo", "Cmd-Z");

    Commands commands = new Commands(MESSAGES, chosen);

    assertEquals(Shortcuts.parse("Cmd-Z"), commands.get(CommandId.CAPTURE).shortcut());
    // The default of another action gives way.
    assertEquals(Optional.empty(), commands.get(CommandId.UNDO).shortcut());
    assertEquals(Optional.empty(), commands.get(CommandId.PALETTE).shortcut());
    assertEquals(Shortcuts.parse("Cmd-F"), commands.get(CommandId.SEARCH).shortcut());
    assertEquals(
        List.of(
            new ShortcutProblem("no-such-action", ShortcutProblem.Kind.UNKNOWN_ACTION),
            new ShortcutProblem("search", ShortcutProblem.Kind.INVALID_SHORTCUT),
            new ShortcutProblem("redo", ShortcutProblem.Kind.CONFLICT)),
        commands.problems());
  }

  @Test
  void shortcutsAreMadeOfKeyCodes() {
    assertEquals(
        Optional.of(
            new KeyCodeCombination(
                KeyCode.S, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN)),
        Shortcuts.parse("Cmd-Shift-S"));
    assertEquals(
        Optional.of(new KeyCodeCombination(KeyCode.COMMA, KeyCombination.SHORTCUT_DOWN)),
        Shortcuts.parse("cmd-,"));
    assertEquals(
        Optional.of(new KeyCodeCombination(KeyCode.MINUS, KeyCombination.CONTROL_DOWN)),
        Shortcuts.parse("Ctrl--", OperatingSystem.MACOS));
    for (OperatingSystem system : List.of(OperatingSystem.WINDOWS, OperatingSystem.LINUX)) {
      assertEquals(
          Optional.of(new KeyCodeCombination(KeyCode.MINUS, KeyCombination.SHORTCUT_DOWN)),
          Shortcuts.parse("Ctrl--", system));
    }
    assertEquals(
        Optional.of(new KeyCodeCombination(KeyCode.DIGIT1, KeyCombination.ALT_DOWN)),
        Shortcuts.parse("Alt-1"));
    assertEquals(Optional.of(new KeyCodeCombination(KeyCode.F12)), Shortcuts.parse("F12"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "-", "Cmd-", "-S", "Cmd-Cmd-S", "Cmd-Foo", "F99", "é", "Cmd S"})
  void otherTextsAreNoShortcut(String text) {
    assertEquals(Optional.empty(), Shortcuts.parse(text));
  }

  @Test
  void onlyWhatBringsSomethingBackIsForThePastAndItWrites() {
    List<CommandId> past = Stream.of(CommandId.values()).filter(CommandId::isFromThePast).toList();
    assertEquals(
        List.of(CommandId.RESTORE_VERSION, CommandId.RESTORE_ENTRY, CommandId.TAKE_BACK_PASSAGE),
        past);
    assertTrue(past.stream().allMatch(CommandId::mayWrite));
  }
}
