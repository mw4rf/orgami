package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.note.LinkSheet;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * The demonstration of plan/M8.md from its first step to its last, on a copy of the sample, begun
 * with each of the key maps and ended with the next one.
 */
@ExtendWith(HeadlessFx.class)
class NoteScenarioTest {
  private static final UUID NEW = UUID.fromString("11111111-2222-4333-8444-555555555555");

  private static final UUID LINKED = UUID.fromString("66666666-7777-4888-8999-aaaaaaaaaaaa");

  /** The days of the entries: that of the one that is edited is today, the other is linked to. */
  private static final LocalDate EDITED = LocalDate.of(2026, 12, 4);

  private static final LocalDate TARGET = LocalDate.of(2027, 2, 14);

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  // --- Support -------------------------------------------------------------------

  private void press(KeyCode code, String typed) {
    HeadlessFx.run(() -> {
      note.control()
          .fireEvent(
              new KeyEvent(
                  KeyEvent.KEY_PRESSED,
                  KeyEvent.CHAR_UNDEFINED,
                  "",
                  code,
                  false,
                  false,
                  false,
                  false));
      note.control()
          .fireEvent(
              new KeyEvent(
                  KeyEvent.KEY_TYPED, typed, "", KeyCode.UNDEFINED, false, false, false, false));
    });
  }

  /** Types keys: {@code ⏎} is Enter, {@code ⇥} is Tab. */
  private void type(String keys) {
    for (String part : keys.split("(?<=[⏎⇥])|(?=[⏎⇥])")) {
      switch (part) {
        case "⏎" -> press(KeyCode.ENTER, "\r");
        case "⇥" -> press(KeyCode.TAB, "\t");
        default -> note.typeKeys(part);
      }
    }
  }

  /** Types at the end of a line that is there once, as each key map does it. */
  private void append(Keymap keymap, String line, String keys) {
    HeadlessFx.run(() -> {
      String text = "\n" + note.editor().text() + "\n";
      int start = text.indexOf("\n" + line + "\n");
      assertTrue(start >= 0 && start == text.lastIndexOf("\n" + line + "\n"), "there once");
      note.editor().requestFocus();
      note.editor().moveTo(start + (keymap == Keymap.VIM ? 0 : line.length()));
    });
    if (keymap == Keymap.VIM) {
      note.typeKeys("A");
    }
    type(keys);
  }

  /** Ends what is typed, which Vim has a key for. */
  private void ended(Keymap keymap) {
    if (keymap == Keymap.VIM) {
      press(KeyCode.ESCAPE, "\u001b");
    }
  }

  private void use(Keymap keymap) {
    files.preferences(
        files
            .read(files.preferencesFile())
            .replaceFirst("\nkeymap = \"[a-z]*\"", "\nkeymap = \"" + keymap.word() + "\""));
  }

  private void edit(EntryInfo entry) {
    select(entry);
    note.run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", note::isEditing);
    HeadlessFx.awaitLayout(note.scene);
  }

  private void select(EntryInfo entry) {
    HeadlessFx.waitUntil("row", () -> note.list().select(row -> Sample.isOf(row, entry)));
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            note.workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().line() == entry.line())
                .isPresent());
    HeadlessFx.awaitLayout(note.scene);
  }

  private EntryInfo planned(String keyword, LocalDate day) {
    return Sample.only(
        note.session, entry -> Sample.has(entry, keyword, day) && Sample.isOpen(entry));
  }

  /** Saves, and compares the bytes: nothing but the text of the entry has changed. */
  private void saveAndAssert(String expected) {
    note.run(CommandId.SAVE);
    note.awaitSaved();
    HeadlessFx.waitUntil("file", () -> files.read(note.file).equals(expected));
    assertTrue(files.read(note.file).equals(expected), "the file");
    HeadlessFx.waitUntil(
        "state",
        () ->
            note.session.stateProperty().get().content().outline(note.file).stream()
                .anyMatch(file -> file.file().document().text().equals(expected)));
    HeadlessFx.awaitLayout(note.scene);
  }

  private LinkSheet sheet() {
    return fx(() -> (LinkSheet) note.scene.getRoot().lookup(".link-sheet"));
  }

  private void link(EntryInfo target) {
    choose(target);
    HeadlessFx.waitUntil("link", () -> note.text().contains("[[id:"));
  }

  private void choose(EntryInfo target) {
    note.run(CommandId.INSERT_LINK);
    HeadlessFx.waitUntil("sheet", () -> sheet() != null);
    HeadlessFx.run(() -> sheet().field().setText(target.title()));
    HeadlessFx.waitUntil("places", () -> !sheet().isSearching());
    assertTrue(fx(() -> sheet().rows().getFirst().name()).equals(target.title()), "first place");
    HeadlessFx.run(() ->
        sheet()
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
    HeadlessFx.waitUntil("sheet closed", () -> sheet() == null);
  }

  // --- The scenario ------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theDemonstrationOfTheNotes(Keymap first) {
    files = new TestWorkspace(directory);
    files.today = EDITED;
    files.clock = Clock.fixed(Instant.parse(EDITED + "T09:30:00Z"), ZoneOffset.UTC);
    Sample.FIRST.copyTo(files);
    use(first);
    note = new NoteWindow(files, files.demo(), Messages.load(Messages.Language.ENGLISH));
    HeadlessFx.run(() -> note.workbench.notebook().setIdentifiers(() -> NEW));
    final String start = files.read(note.file);
    EntryInfo entry = planned("SCHEDULED", EDITED);
    EntryInfo target = planned("DEADLINE", TARGET);
    String identifier = target.ownProperty("ID").orElseThrow().text();

    // A text with a link to another entry, then a small table and a list with boxes.
    edit(entry);
    assertEquals("", note.text());
    append(first, "", "Bring water.⏎See ");
    link(target);
    ended(first);
    String linked = "See [[id:" + identifier + "][" + target.title() + "]]";
    append(first, linked, "⏎⏎| path | time |⇥oak⇥10");
    ended(first);
    append(first, "Bring water.", "⏎- [ ] boots⏎map");
    ended(first);
    note.run(CommandId.TOGGLE_CHECKBOX);
    assertTrue(files.read(note.file).equals(start), "nothing is written before it is saved");
    String body =
        "Bring water.\n- [ ] boots\n- [X] map\n"
            + linked
            + "\n\n| path | time |\n| oak  | 10     |\n";
    // The entry had no text: it begins where the next headline is.
    int place = entry.entry().ownSpan().end();
    saveAndAssert(start.substring(0, place) + body + start.substring(place));

    // The target knows what links to it.
    note.press("note-editor.close");
    select(moved(target));
    var places = note.workbench.backlinks().ofEntry();
    HeadlessFx.waitUntil("backlink", () -> places.shown().total() == 1);
    HeadlessFx.awaitLayout(note.scene);
    LinkedFrom.Row from = places.shown().rows().getFirst();
    assertTrue(from.entry().orElseThrow().title().equals(entry.title()), "where the link is");
    assertTrue(from.line().equals("See " + target.title()), "its line");
    assertTrue(note.says("Linked from 1 place"));
    HeadlessFx.run(() -> places.buttons().getFirst().fire());
    HeadlessFx.waitUntil(
        "source",
        () ->
            note.workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().line() == moved(entry).line())
                .isPresent());

    // The note of the day, in a folder that the user agrees to, then above the list of the day.
    String day = files.today.toString();
    note.run(CommandId.OPEN_DAILY_NOTE);
    note.press("note-editor.missing.create");
    note.awaitSaid("notes.folder.title", "journal");
    note.press("notes.folder.yes");
    Path daily = files.root().resolve("journal/" + day + ".org");
    HeadlessFx.waitUntil(
        "note", () -> note.editor().passage().isPresent() && note.text().endsWith(day + "\n"));
    append(first, "#+title: " + day, "⏎⏎Saw a heron.");
    ended(first);
    note.run(CommandId.SAVE);
    note.awaitSaved();
    String noted =
        ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n#+title: " + day + "\n\nSaw a heron.\n";
    assertEquals(noted, files.read(daily));
    note.press("note-editor.close");
    note.run(CommandId.GO_TODAY);
    EntryInfo listed = moved(entry);
    HeadlessFx.waitUntil(
        "day",
        () ->
            note.workbench.dayNote().text().equals("Saw a heron.")
                && NoteWindow.isInSight(note.workbench.dayNote())
                && note.list().statusProperty().get() == AgendaListView.Status.READY
                && note.list().listProperty().get().items().stream()
                    .anyMatch(item -> item instanceof EntryRow row && Sample.isOf(row, listed)));
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(
        fx(() -> {
          var above = note.workbench.dayNote();
          return above.localToScene(above.getLayoutBounds()).getMaxY()
              <= note.list().localToScene(note.list().getLayoutBounds()).getMinY();
        }));

    // With another key map, which counts at once, the same entry again.
    Keymap second = Keymap.values()[(first.ordinal() + 1) % Keymap.values().length];
    use(second);
    note.session.refresh();
    HeadlessFx.waitUntil(
        "key map",
        () -> note.session.stateProperty().get().preferences().editor().keymap() == second);
    HeadlessFx.awaitLayout(note.scene);
    edit(moved(entry));
    append(second, "Bring water.", " And bread.");
    ended(second);
    String mine = body.replace("water.", "water. And bread.");
    assertTrue(note.text().equals(mine), "what is typed");

    // Another program changes the same line meanwhile.
    String theirs = body.replace("water.", "tea.");
    files.edit(note.file, "Bring water.\n", "Bring tea.\n");
    String changed = files.read(note.file);
    files.refresh(note.session, note.file);
    note.awaitSaid("note-editor.conflict.title");
    assertTrue(note.text().equals(mine), "what is typed is kept");
    assertTrue(files.read(note.file).equals(changed), "the file is as the other program left it");
    note.press("note-editor.conflict.compare");
    assertTrue(note.says("\u2212 " + note.messages.text("note-editor.compare.file")));
    note.press("note-editor.conflict.both");
    note.awaitSaved();
    String end = start.substring(0, place) + theirs + "\n" + mine + start.substring(place);
    HeadlessFx.waitUntil("file", () -> files.read(note.file).equals(end));
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    assertEquals(noted, files.read(daily));

    // It does so again, and what is typed is given up.
    append(second, "Bring water. And bread.", " Not kept.");
    ended(second);
    files.edit(note.file, "Bring tea.\n", "Bring milk.\n");
    String again = end.replace("Bring tea.\n", "Bring milk.\n");
    files.refresh(note.session, note.file);
    note.awaitSaid("note-editor.conflict.title");
    note.press("note-editor.conflict.discard");
    assertTrue(note.text().equals((theirs + "\n" + mine).replace("tea.", "milk.")), "theirs");
    assertTrue(files.read(note.file).equals(again), "nothing is written");

    // A link to an entry without identifier, which another program adds, gives it one.
    HeadlessFx.run(() -> note.workbench.links().setIdentifiers(() -> LINKED));
    Path added = files.write("added.org", "* Heron pond\n");
    files.refresh(note.session, added);
    HeadlessFx.waitUntil(
        "added",
        () -> Sample.entries(note.session).anyMatch(one -> Sample.path(one).equals(added)));
    append(second, "Bring water. And bread.", " See ");
    choose(Sample.only(note.session, one -> Sample.path(one).equals(added)));
    HeadlessFx.waitUntil("link", () -> note.text().contains("[[id:" + LINKED + "][Heron pond]]"));
    ended(second);
    assertEquals(
        "* Heron pond\n:PROPERTIES:\n:ID:       " + LINKED + "\n:END:\n", files.read(added));
    assertTrue(files.read(note.file).equals(again), "the text is not saved by that");
    saveAndAssert(
        again.replace(" And bread.\n", " And bread. See [[id:" + LINKED + "][Heron pond]]\n"));
  }

  /** An entry as the window has it now: the lines above it may have changed. */
  private EntryInfo moved(EntryInfo entry) {
    return Sample.only(
        note.session,
        one -> identifier(one).isPresent() && identifier(one).equals(identifier(entry)));
  }

  private static Optional<String> identifier(EntryInfo entry) {
    return entry.ownProperty("ID").map(PropertyValue::text);
  }
}
