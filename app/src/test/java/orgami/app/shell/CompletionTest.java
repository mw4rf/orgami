package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import javafx.event.EventType;
import javafx.scene.control.ListView;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.keys.KeyMode;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateWords;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.note.LinkSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** The list under a link that is typed, in the text as it is in the file. */
@ExtendWith(HeadlessFx.class)
class CompletionTest {
  private static final String NOTES = "[notes]\nroots = [\"notes\"]\n";
  private static final String SHELVES =
      """
      #+title: Shelves
      * Oak
      :PROPERTIES:
      :ID: oak-1
      :END:
      Strong wood.
      ** Acorn
      * Pine
      """;

  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000001");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path shelves;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    shelves = files.write("notes/shelves.org", SHELVES);
    files.write("notes/herons.org", "#+title: Herons\n");
  }

  @AfterEach
  void close() {
    closeWindow();
    files.close();
  }

  private void closeWindow() {
    if (note != null) {
      HeadlessFx.run(() -> note.editor().open(note.editor().passage().orElseThrow(), state()));
      note.close();
      note = null;
    }
  }

  private orgami.app.session.SessionState state() {
    return note.session.stateProperty().get();
  }

  /** Opens a whole file in the editor; the last bar is the place of the caret. */
  private void open(String marked, String settings) {
    open(marked, settings, Language.ENGLISH);
  }

  private void open(String marked, String settings, Language language) {
    int caret = marked.lastIndexOf('|');
    String text = marked.substring(0, caret) + marked.substring(caret + 1);
    note = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), settings + NOTES, language);
    HeadlessFx.run(() -> {
      note.workbench.links().setIdentifiers(() -> NEW);
      note.workbench.edit(Passage.wholeFile(state().content().outline(note.file).orElseThrow()));
    });
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(() -> note.editor().moveTo(caret));
    HeadlessFx.run(note.editor()::requestFocus);
  }

  @SuppressWarnings("unchecked")
  private ListView<Suggestion> list() {
    return (ListView<Suggestion>) note.scene.getRoot().lookup(".completion-rows");
  }

  private boolean isOpen() {
    return NoteWindow.fx(() -> list() != null);
  }

  private List<String> labels() {
    return NoteWindow.fx(() ->
        list() == null ? List.of() : list().getItems().stream().map(Suggestion::label).toList());
  }

  private void awaitLabels(String... labels) {
    HeadlessFx.waitUntil("list", () -> labels().equals(List.of(labels)));
  }

  /** Waits until everything that a key has caused is done. */
  private void settle() {
    for (int i = 0; i < 3; i++) {
      HeadlessFx.awaitLayout(note.scene);
    }
  }

  private void key(KeyCode code, String character) {
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code);
      fire(KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED);
    });
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code) {
    note.control().fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
  }

  private void enter() {
    key(KeyCode.ENTER, "\r");
  }

  private void escape() {
    key(KeyCode.ESCAPE, "\u001b");
  }

  private void awaitText(String expected) {
    HeadlessFx.waitUntil("text", () -> note.text().equals(expected));
  }

  /** What a command of the menu writes for the same choice. */
  private String written(CommandId command, String typed, String marked, String settings) {
    files.write("notes/shelves.org", SHELVES);
    open(marked, settings);
    String before = note.text();
    note.run(command);
    HeadlessFx.waitUntil(
        "sheet", () -> note.scene.getRoot().lookup(".link-sheet") instanceof LinkSheet);
    LinkSheet sheet = NoteWindow.fx(() -> (LinkSheet) note.scene.getRoot().lookup(".link-sheet"));
    HeadlessFx.run(() -> sheet.field().setText(typed));
    HeadlessFx.waitUntil("places", () -> !sheet.isSearching());
    HeadlessFx.run(() ->
        sheet
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
    HeadlessFx.waitUntil("link", () -> !note.text().equals(before) && note.text().contains("[["));
    String text = note.text() + "\n--\n" + files.read(shelves);
    closeWindow();
    return text;
  }

  // --- What is written -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"See |.\n", "* One\nSee |\n", "- See | there\n"})
  void aNoteIsWrittenAsByItsCommand(String marked) {
    for (String settings :
        List.of("[ids]\nlink_with_id = false\n", "[ids]\nlink_with_id = true\n")) {
      String expected = written(CommandId.LINK_TO_NOTE, "shel", marked, settings);
      files.write("notes/shelves.org", SHELVES);
      open(marked, settings);
      String before = note.text();
      note.typeKeys("[[shel");
      awaitLabels("Shelves");
      enter();
      HeadlessFx.waitUntil("link", () -> note.text().contains("]["));
      assertEquals(expected, note.text() + "\n--\n" + files.read(shelves));
      assertFalse(isOpen());
      assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
      // The link is one step; what was typed comes back.
      HeadlessFx.run(note.editor()::undo);
      assertTrue(note.text().contains("[[shel"));
      HeadlessFx.run(note.editor()::undo);
      HeadlessFx.run(note.editor()::undo);
      HeadlessFx.run(note.editor()::undo);
      assertEquals(before, note.text());
      closeWindow();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"*pine", "*oak", "*acorn"})
  void aHeadingIsWrittenAsByItsCommand(String typed) {
    for (String settings :
        List.of("[ids]\nlink_with_id = false\n", "[ids]\nlink_with_id = true\n")) {
      String expected = written(CommandId.INSERT_LINK, typed, "* One\nSee |.\n", settings);
      files.write("notes/shelves.org", SHELVES);
      open("* One\nSee |.\n", settings);
      note.typeKeys("[[" + typed);
      HeadlessFx.waitUntil("list", () -> labels().size() == 1);
      key(KeyCode.TAB, "\t");
      HeadlessFx.waitUntil("link", () -> note.text().contains("]["));
      assertEquals(expected, note.text() + "\n--\n" + files.read(shelves));
      closeWindow();
    }
  }

  @Test
  void aHeadingOfTheSameFileGetsItsIdentifierAsByTheCommand() {
    String settings = "[ids]\nlink_with_id = true\n";
    open("* Two\nHere.\n* One\nSee |.\n", settings);
    note.typeKeys("[[*two");
    awaitLabels("Two");
    enter();
    String drawer = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n";
    awaitText("* Two\n" + drawer + "Here.\n* One\nSee [[id:" + NEW + "][Two]].\n");
    note.assertFile("* Two\n" + drawer + "Here.\n* One\nSee .\n");
  }

  private static final String WITH_ID = "[ids]\nlink_with_id = true\n";
  private static final String DRAWER = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n";

  @Test
  void aHeadingOfTheSameFileGetsItsIdentifierOnceTheRestIsSaved() {
    open("* Two\nHere.\n* One\nSee |", WITH_ID);
    String before = note.text();
    note.typeKeys("more [[*two");
    awaitLabels("Two");
    enter();
    String link = "[[id:" + NEW + "][Two]]";
    HeadlessFx.waitUntil("link", () -> note.text().contains(link));
    // The save has added the last line break; the link itself is not saved yet.
    assertEquals("* Two\n" + DRAWER + "Here.\n* One\nSee more " + link + "\n", note.text());
    note.assertFile("* Two\n" + DRAWER + "Here.\n* One\nSee more \n");
    assertEquals(List.of(), note.banners());
    assertFalse(isOpen());
    HeadlessFx.run(note.editor()::undo);
    assertEquals("* Two\n" + DRAWER + "Here.\n* One\nSee more \n", note.text());
    for (int i = 0; i < 40 && !note.text().equals(before); i++) {
      HeadlessFx.run(note.editor()::undo);
    }
    assertEquals(before, note.text());
  }

  /** The heading itself is another one than in the file until it is saved. */
  @Test
  void aHeadingThatHasChangedGetsItsIdentifierToo() {
    open("* Two\nHere|.\n* One\nSee .\n", WITH_ID);
    note.typeKeys(" now");
    HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("See ") + 4));
    note.typeKeys("[[*two");
    awaitLabels("Two");
    enter();
    awaitText("* Two\n" + DRAWER + "Here now.\n* One\nSee [[id:" + NEW + "][Two]].\n");
    note.assertFile("* Two\n" + DRAWER + "Here now.\n* One\nSee .\n");
  }

  /** Which of the two it was cannot be known: no link is better than one to the other heading. */
  @Test
  void aHeadingThatHasChangedAndHasANamesakeGetsNoLink() {
    open("* Two\nHere|.\n* Two\nThere.\n* One\nSee .\n", WITH_ID);
    note.typeKeys(" now");
    HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("See ") + 4));
    note.typeKeys("[[*two");
    awaitLabels("Two", "Two");
    enter();
    HeadlessFx.waitUntil(
        "told",
        () ->
            note.control().lookup(".editor-prompt") instanceof javafx.scene.control.Label label
                && note.messages.text("editor.link.gone").equals(label.getText()));
    String saved = "* Two\nHere now.\n* Two\nThere.\n* One\nSee ";
    assertEquals(saved + "[[*two.\n", note.text());
    note.assertFile(saved + ".\n");
  }

  @Test
  void whatIsTypedStaysIfTheRestCannotBeSaved() throws IOException {
    open("* Two\nHere.\n* One\nSee |.\n", WITH_ID);
    note.typeKeys("more [[*two");
    awaitLabels("Two");
    // The folder takes no new file, so nothing can be written there.
    assertTrue(files.root().toFile().setWritable(false));
    try {
      enter();
      HeadlessFx.waitUntil("told", () -> !note.banners().isEmpty());
      awaitText("* Two\nHere.\n* One\nSee more [[*two.\n");
      settle();
      assertFalse(isOpen());
    } finally {
      assertTrue(files.root().toFile().setWritable(true));
    }
    note.assertFile("* Two\nHere.\n* One\nSee .\n");
  }

  /** The text of one entry must not have a heading of its level: this is said beside it. */
  @Test
  void whatIsWrongInTheRestIsSaidAsForASave() {
    String text = "* Two\nHere.\n* One\nSee this.\n";
    open(text + "|", WITH_ID);
    HeadlessFx.run(() -> {
      var one = state().content().outline(note.file).orElseThrow().entries().get(1);
      note.workbench.edit(Passage.section(new SelectedEntry(one)));
    });
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(() -> {
      note.editor().requestFocus();
      note.editor().moveTo(0);
      note.control().type("* New\n");
    });
    note.typeKeys("[[*two");
    awaitLabels("Two");
    enter();
    note.awaitSaid("note-editor.refused.title", "1");
    HeadlessFx.waitUntil("typed", () -> note.text().equals("* New\n[[*twoSee this.\n"));
    settle();
    assertTrue(note.says(note.messages.text("note-editor.refused.title", "1")));
    note.assertFile(text);
  }

  @Test
  void aRehearsalOnlySaysThatTheTextIsToBeSavedFirst() {
    open("* Two\nHere.\n* One\nSee |.\n", WITH_ID + "[safety]\ndry_run = true\n");
    note.typeKeys("more [[*two");
    awaitLabels("Two");
    enter();
    HeadlessFx.waitUntil(
        "told",
        () ->
            note.control().lookup(".editor-prompt") instanceof javafx.scene.control.Label label
                && note.messages.text("editor.link.save-first").equals(label.getText()));
    settle();
    assertTrue(note.text().contains("See more [[*two"));
    assertFalse(isOpen());
    note.assertFile("* Two\nHere.\n* One\nSee .\n");
  }

  // --- Days ------------------------------------------------------------------

  private static final String PLAIN = "[ids]\nlink_with_id = false\n";

  /** Today is Wednesday 2 December 2026. */
  @ParameterizedTest
  @CsvSource({
    "ENGLISH, today, 2026-12-02",
    "ENGLISH, Tomorrow, 2026-12-03",
    "ENGLISH, yesterday, 2026-12-01",
    "ENGLISH, monday, 2026-12-07",
    "ENGLISH, wednesday, 2026-12-09",
    "ENGLISH, 2027-02-03, 2027-02-03",
    "FRENCH, aujourd'hui, 2026-12-02",
    "FRENCH, demain, 2026-12-03",
    "FRENCH, hier, 2026-12-01",
    "FRENCH, lundi, 2026-12-07",
    "FRENCH, dimanche, 2026-12-06",
    "FRENCH, today, 2026-12-02",
    "FRENCH, 3.2.2027, 2027-02-03"
  })
  void aWordFindsItsDayBeforeTheNotes(Language language, String typed, LocalDate day) {
    files.today = LocalDate.of(2026, 12, 2);
    files.write("notes/word.org", "#+title: About " + typed + "\n");
    open("See |.\n", PLAIN, language);
    String date = new DateWords(note.messages, files.today).full(day);
    // The apostrophe has no pair here.
    note.typeKeys("[[" + typed);
    awaitLabels(date, "About " + typed);
    assertEquals("Journal", NoteWindow.fx(() -> list().getItems().getFirst().detail()));
    enter();
    HeadlessFx.waitUntil("link", () -> note.text().contains("]["));
    assertEquals("See [[file:journal/" + day + ".org][" + date + "]].\n", note.text());
    HeadlessFx.run(note.editor()::undo);
    assertTrue(note.text().contains("[[" + typed), note.text());
  }

  @Test
  void aWordThatIsBegunGivesTheNotesFirstAndTwoDaysAtMost() {
    files.today = LocalDate.of(2026, 12, 2);
    files.write("notes/toast.org", "#+title: Toast\n");
    files.write("notes/thumb.org", "#+title: Thumb\n");
    open("|\n", PLAIN);
    DateWords words = new DateWords(note.messages, files.today);
    note.typeKeys("[[t");
    HeadlessFx.waitUntil("notes", () -> labels().contains("Toast"));
    assertFalse(labels().contains(words.full(files.today)));
    note.typeKeys("o");
    awaitLabels("Toast", words.full(files.today), words.full(files.today.plusDays(1)));
    note.typeKeys("m");
    awaitLabels(words.full(files.today.plusDays(1)));
  }

  /** What {@code LinkWriter.toDay} says for each state of the notes of the days. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aDayWithANoteIsALinkToThisNote(boolean byId) {
    files.today = LocalDate.of(2026, 12, 2);
    Path day = files.write("journal/2026-12-03.org", "#+title: Frost\nCold.\n");
    open("See |.\n", byId ? WITH_ID : PLAIN);
    note.typeKeys("[[tomorrow");
    awaitLabels("Thursday 3 December 2026");
    enter();
    awaitText(
        byId
            ? "See [[id:" + NEW + "][Frost]].\n"
            : "See [[file:journal/2026-12-03.org][Frost]].\n");
    assertEquals(byId, files.read(day).contains(NEW.toString()));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[notes.daily]\nmode = \"datetree\"\ndatetree_file = \"tree.org\"\n",
        "[notes.daily]\nmode = \"off\"\n"
      })
  void aDayWithoutAFileOfItsOwnIsADate(String daily) {
    files.today = LocalDate.of(2026, 12, 2);
    open("See |.\n", PLAIN + daily);
    String before = note.text();
    note.typeKeys("[[tomorrow");
    awaitLabels("Thursday 3 December 2026");
    enter();
    awaitText("See [2026-12-03 Thu].\n");
    HeadlessFx.run(note.editor()::undo);
    assertEquals("See [[tomorrow.\n", note.text());
    for (int i = 0; i < 20 && !note.text().equals(before); i++) {
      HeadlessFx.run(note.editor()::undo);
    }
    assertEquals(before, note.text());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theBracketsThatCloseByThemselvesGoWithTheLink(boolean pairs) {
    open("See | x\n", "[ids]\nlink_with_id = false\n[editor]\nauto_pair = " + pairs + "\n");
    note.typeKeys("[[her");
    assertEquals(pairs ? "See [[her]] x\n" : "See [[her x\n", note.text());
    awaitLabels("Herons");
    enter();
    awaitText("See [[file:notes/herons.org][Herons]] x\n");
  }

  // --- A link right after another one -------------------------------------------

  /** Presses the key that takes a suggestion and types on, before anything else can happen. */
  private void takeAndType(String text) {
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.ENTER);
      fire(KeyEvent.KEY_TYPED, "\r", KeyCode.UNDEFINED);
      typeNow(text);
    });
  }

  private void typeNow(String text) {
    text.chars()
        .mapToObj(Character::toString)
        .forEach(letter -> {
          fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.UNDEFINED);
          fire(KeyEvent.KEY_TYPED, letter, KeyCode.UNDEFINED);
        });
  }

  /** Brackets that close by themselves make a link of what is typed, before it is finished. */
  private static final String PAIRS = "[editor]\nauto_pair = true\n";

  private static final String HERONS = "[[file:notes/herons.org][Herons]]";
  private static final String OF_SHELVES = "[[file:notes/shelves.org][Shelves]]";

  /** With other words that are not saved, and without; between two links, and with none. */
  @ParameterizedTest
  @CsvSource({
    "'', ' and ', true", "'', ' and ', false", "'', '', true", "'', '', false",
    "'more ', ' and ', true", "'more ', ' and ', false", "'more ', '', true", "'more ', '', false"
  })
  void aLinkIsOfferedRightAfterAnotherOne(String unsaved, String between, boolean pairs) {
    open("See | x\n", PLAIN + "[editor]\nauto_pair = " + pairs + "\n");
    note.typeKeys(unsaved + "[[her");
    awaitLabels("Herons");
    takeAndType(between + "[[shel");
    HeadlessFx.waitUntil("first", () -> note.text().contains(HERONS));
    awaitLabels("Shelves");
    enter();
    awaitText("See " + unsaved + HERONS + between + OF_SHELVES + " x\n");
    assertEquals(
        ("See " + unsaved + HERONS + between + OF_SHELVES).length(), note.caret().column());
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void eachKeyMapOffersALinkRightAfterAnotherOne(Keymap keymap) {
    open("|\n", PLAIN + PAIRS + "keymap = \"" + keymap.name().toLowerCase(Locale.ROOT) + "\"\n");
    if (keymap == Keymap.VIM) {
      note.typeKeys("i");
    }
    note.typeKeys("[[her");
    awaitLabels("Herons");
    takeAndType(" and [[shel");
    awaitLabels("Shelves");
    enter();
    awaitText(HERONS + " and " + OF_SHELVES + "\n");
  }

  /** A letter with its accent is not finished yet: the link waits for it. */
  @Test
  void aLinkIsWrittenOnceTheNextLetterIsComposed() {
    open("|\n", PLAIN + PAIRS);
    note.typeKeys("[[her");
    awaitLabels("Herons");
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.ENTER);
      fire(KeyEvent.KEY_TYPED, "\r", KeyCode.UNDEFINED);
      compose("^", "");
    });
    settle();
    assertEquals("\n", note.text());
    HeadlessFx.run(() -> compose("", "\u00ea"));
    awaitText(HERONS + "\u00ea\n");
  }

  private void compose(String composed, String committed) {
    note.control()
        .fireEvent(
            new InputMethodEvent(
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                composed.isEmpty()
                    ? List.of()
                    : List.of(
                        new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW)),
                committed,
                composed.length()));
  }

  /** Neither list is there yet when its suggestion is taken. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void twoLinksAreTakenBeforeTheirLists(boolean pairs) {
    open("See | x\n", PLAIN + "[editor]\nauto_pair = " + pairs + "\n");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    HeadlessFx.run(() -> typeNow("shel"));
    takeAndType(" and [[");
    HeadlessFx.waitUntil("second list", () -> labels().size() == 2);
    HeadlessFx.run(() -> typeNow("her"));
    takeAndType(" too");
    awaitText("See " + OF_SHELVES + " and " + HERONS + " too x\n");
  }

  /** The first one needs an identifier in this file, which is saved for it. */
  @ParameterizedTest
  @CsvSource({"'', true", "'', false", "'more ', true", "'more ', false"})
  void aLinkIsOfferedWhileTheTextIsSavedForAnotherOne(String unsaved, boolean pairs) {
    open("* Two\nHere.\n* One\nSee |", WITH_ID + "[editor]\nauto_pair = " + pairs + "\n");
    note.typeKeys(unsaved + "[[*two");
    awaitLabels("Two");
    takeAndType(" and [[*acorn");
    String link = "[[id:" + NEW + "][Two]]";
    HeadlessFx.waitUntil("first", () -> note.text().contains(link));
    awaitLabels("Acorn");
    assertTrue(
        note.text()
            .startsWith(
                "* Two\n" + DRAWER + "Here.\n* One\nSee " + unsaved + link + " and [[*acorn"),
        note.text());
    assertEquals(List.of(), note.banners());
  }

  /** The save adds the last line break, so that the line of the link is another one. */
  @Test
  void theListStaysWhileTheTextIsSaved() {
    open("* One\nSee |", PLAIN + PAIRS);
    note.typeKeys("[[her");
    awaitLabels("Herons");
    note.run(CommandId.SAVE);
    HeadlessFx.waitUntil("saved", () -> !NoteWindow.fx(() -> note.editor().isModified()));
    settle();
    assertEquals("* One\nSee [[her]]\n", note.text());
    awaitLabels("Herons");
    note.typeKeys("o");
    settle();
    awaitLabels("Herons");
    enter();
    awaitText("* One\nSee " + HERONS + "\n");
  }

  @Test
  void aLinkIsOfferedBeforeAnotherOneOfItsLine() {
    open("See | and [[https://example.org/][this]].\n", PLAIN + PAIRS);
    HeadlessFx.run(() -> typeNow("[[her"));
    awaitLabels("Herons");
    enter();
    awaitText("See " + HERONS + " and [[https://example.org/][this]].\n");
  }

  @Test
  void whatIsTypedOnStaysBehindALinkThatCannotBeWritten() throws IOException {
    open("* Two\nHere.\n* One\nSee |.\n", WITH_ID);
    note.typeKeys("more [[*two");
    awaitLabels("Two");
    assertTrue(files.root().toFile().setWritable(false));
    try {
      takeAndType(" and [[*acorn");
      HeadlessFx.waitUntil("told", () -> !note.banners().isEmpty());
      awaitText("* Two\nHere.\n* One\nSee more [[*two and [[*acorn.\n");
      awaitLabels("Acorn");
    } finally {
      assertTrue(files.root().toFile().setWritable(true));
    }
  }

  /** The first letters create the note, whose text comes while the link is typed. */
  @Test
  void theListStaysWhileTheNoteIsCreated() {
    files.write("journal/x.org", "x\n");
    open("|\n", PLAIN + PAIRS);
    note.run(CommandId.SHOW_DAY_NOTE);
    String missing = note.messages.text("note-editor.missing.title");
    note.awaitSaid("note-editor.missing.title");
    HeadlessFx.waitUntil("ready", () -> note.editor().focusedProperty().get());
    HeadlessFx.run(() -> typeNow("[[her"));
    HeadlessFx.waitUntil("created", () -> !note.says(missing));
    awaitLabels("Herons");
    note.typeKeys("o");
    settle();
    awaitLabels("Herons");
    enter();
    HeadlessFx.waitUntil("link", () -> note.text().endsWith("herons.org][Herons]]"));
  }

  @Test
  void theNoteIsLeftOnceTheLinkIsWritten() {
    open("See |.\n", PLAIN + PAIRS);
    note.typeKeys("[[her");
    awaitLabels("Herons");
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.ENTER);
      note.workbench.notes().leave(() -> {});
    });
    HeadlessFx.waitUntil("left", () -> note.editor().passage().isEmpty());
    note.assertFile("See " + HERONS + ".\n");
    note.close();
    note = null;
  }

  @Test
  void fiftyLinksInARowAreAllOffered() {
    open("|\n", PLAIN + PAIRS);
    StringBuilder expected = new StringBuilder();
    note.typeKeys("[[her");
    for (int i = 0; i < 50; i++) {
      boolean herons = i % 2 == 0;
      awaitLabels(herons ? "Herons" : "Shelves");
      // Now and then a save is under way.
      if (i % 5 == 0) {
        HeadlessFx.run(note.window.commands().get(CommandId.SAVE)::run);
      }
      expected.append(herons ? HERONS : OF_SHELVES).append(", ");
      takeAndType(", [[" + (herons ? "shel" : "her"));
    }
    awaitLabels("Herons");
    enter();
    awaitText(expected + HERONS + "\n");
  }

  // --- The list --------------------------------------------------------------

  @Test
  void theArrowsGoThroughTheListAndTypingGoesOnFiltering() {
    open("|\n", "");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    assertEquals(
        TestWorkspace.shown("notes/herons.org"),
        NoteWindow.fx(() -> list().getItems().getFirst().detail()));
    key(KeyCode.DOWN, "");
    key(KeyCode.DOWN, "");
    assertEquals(1, NoteWindow.fx(() -> list().getSelectionModel().getSelectedIndex()));
    assertTrue(NoteWindow.fx(() -> note.control().getAccessibleHelp()).startsWith("Shelves, "));
    key(KeyCode.UP, "");
    assertEquals(0, NoteWindow.fx(() -> list().getSelectionModel().getSelectedIndex()));
    assertEquals(0, note.caret().line());
    note.typeKeys("s");
    awaitLabels("Herons", "Shelves");
    note.typeKeys("h");
    awaitLabels("Shelves");
    note.typeKeys("zz");
    HeadlessFx.waitUntil("closed", () -> !isOpen());
    assertFalse(NoteWindow.fx(() -> note.control().getAccessibleHelp()).contains("Shelves"));
    key(KeyCode.BACK_SPACE, "\b");
    key(KeyCode.BACK_SPACE, "\b");
    awaitLabels("Shelves");
    note.typeKeys("]]");
    HeadlessFx.waitUntil("closed", () -> !isOpen());
  }

  @Test
  void aKeyThatIsFasterThanTheListTakesWhatWasTyped() {
    open("|\n", "[ids]\nlink_with_id = false\n");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    note.typeKeys("shel");
    enter();
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
  }

  @Test
  void aClickOnALineWritesItsLink() {
    open("|\n", "[ids]\nlink_with_id = false\n");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.click(
        note.scene,
        () ->
            list().lookupAll(".palette-title").stream()
                .filter(one ->
                    one instanceof javafx.scene.control.Label label
                        && label.getText().equals("Shelves"))
                .findFirst()
                .orElseThrow());
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
  }

  @Test
  void theListClosesWhenTheCaretLeavesAndWithTheKeyboard() {
    open("Words |\n", "");
    note.typeKeys("[[her");
    awaitLabels("Herons");
    HeadlessFx.run(() -> note.editor().moveTo(2));
    HeadlessFx.waitUntil("closed", () -> !isOpen());
    HeadlessFx.run(() -> note.editor().moveTo("Words [[her".length()));
    // It is still not finished.
    awaitLabels("Herons");
    note.typeKeys("]] [[");
    awaitLabels("Herons", "Shelves");
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    HeadlessFx.waitUntil("closed", () -> !isOpen());
  }

  /** The bar is the place of the caret. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+begin_src sh\nif |\n#+end_src\n",
        "#+begin_example\n|\n#+end_example\n",
        ": fixed |\n",
        "Some =code | here= then.\n",
        "Some ~code | here~ then.\n",
        "# A comment |\n",
        "* One\n:PROPERTIES:\n:X: |\n:END:\n",
        "See [[https://example.org/|]].\n",
        "See [[file:notes/x.org][her|]].\n"
      })
  void thereIsNoListWhereThereIsNoNewLink(String marked) {
    open(marked, "");
    boolean link = marked.contains("See");
    note.typeKeys(link ? "he" : "[[he");
    settle();
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(isOpen());
    // The same words in the text have one.
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      control.selectAll();
      control.type("[[her");
    });
    awaitLabels("Herons");
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void escapeClosesTheListFirst(Keymap keymap) {
    open(
        "|\n", "[editor]\nkeymap = \"" + keymap.name().toLowerCase(java.util.Locale.ROOT) + "\"\n");
    if (keymap == Keymap.VIM) {
      note.typeKeys("i");
    }
    note.typeKeys("[[her");
    awaitLabels("Herons");
    String typed = note.text();
    escape();
    assertFalse(isOpen());
    assertEquals(typed, note.text());
    assertTrue(note.isEditing());
    // Not again for the same link.
    note.typeKeys("o");
    settle();
    assertFalse(isOpen());
    assertTrue(note.text().contains("[[hero"));
    if (keymap == Keymap.VIM) {
      escape();
      assertTrue(
          NoteWindow.all(note.workbench.notes().node())
              .anyMatch(node ->
                  node instanceof orgami.app.editor.keys.ModeIndicator mode
                      && mode.getText().equals(note.messages.text("editor.mode.normal"))));
      assertFalse(KeyMode.NORMAL.writes());
      // The keys of the normal mode write nothing, and open nothing.
      settle();
      assertFalse(isOpen());
    }
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void eachKeyMapWritesTheLink(Keymap keymap) {
    open(
        "|\n",
        "[ids]\nlink_with_id = false\n[editor]\nkeymap = \""
            + keymap.name().toLowerCase(java.util.Locale.ROOT)
            + "\"\n");
    if (keymap == Keymap.VIM) {
      note.typeKeys("i");
    }
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    key(KeyCode.DOWN, "");
    enter();
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
    assertEquals(0, note.caret().line());
  }

  @Test
  void withoutAFolderOfNotesTheFilesAreOffered() {
    note = new NoteWindow(files, "", "[notes]\nroots = []\n");
    HeadlessFx.run(() ->
        note.workbench.edit(Passage.wholeFile(state().content().outline(note.file).orElseThrow())));
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(note.editor()::requestFocus);
    note.typeKeys("[[");
    HeadlessFx.waitUntil("list", () -> labels().contains("Shelves"));
  }

  // --- The new commands ------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Buy mi|lk\n>* TODO Buy mi|lk\n",
        "|Buy milk\n>* TODO |Buy milk\n",
        "|\n>* TODO |\n",
        "* One\n|\nMore.\n>* One\n** TODO |\nMore.\n",
        "- Buy mi|lk\n>* Buy mi|lk\n",
        "- [ ] Buy mi|lk\n>* TODO Buy mi|lk\n",
        "* Buy mi|lk\n>* TODO Buy mi|lk\n",
        "* TODO Buy mi|lk\n>* DONE Buy mi|lk\n"
      })
  void aLineBecomesATask(String both) {
    String wanted = both.substring(both.indexOf('>') + 1);
    // An item without a box becomes a task as a line of text does.
    wanted = both.startsWith("- Buy") ? wanted.replace("* Buy", "* TODO Buy") : wanted;
    open(both.substring(0, both.indexOf('>')), "[logging]\ndone = \"none\"\n");
    String before = note.text();
    note.run(CommandId.MAKE_TASK);
    assertEquals(wanted.replace("|", ""), note.text().replaceAll("CLOSED: .*\n", ""));
    if (!wanted.contains("DONE")) {
      assertEquals(
          wanted.indexOf('|'), NoteWindow.fx(() -> note.editor().caretInFile()), "the caret");
    }
    HeadlessFx.run(note.editor()::undo);
    assertEquals(before, note.text());
  }

  @Test
  void aTaskHasTheFirstKeywordOfItsFile() {
    open("#+todo: WAIT NEXT | DONE\nCa|ll.\n", "");
    note.run(CommandId.MAKE_TASK);
    assertTrue(note.text().contains("* WAIT Call.\n"), note.text());
  }

  /**
   * The bytes are those of {@code org-toggle-item} in Org 9.8.7, asked in batch:
   *
   * <pre>
   * "x" -> "- x"          "  x" -> "  - x"            "" -> ""
   * "- x" -> "x"          "- [ ] x" -> "[ ] x"        "1. x" -> "x"
   * "-   x" -> "x"        "  - [ ] x" -> "  [ ] x"    "- " -> ""
   * "+ a\nx" -> "+ a\n- x"        "1. a\nx" -> "1. a\n- x"
   * "- a\n  x" -> "- a\n  - x"    "- x\n  more" -> "x\n  more"
   * "1. a\n2. x\n3. b" -> "1. a\nx\n3. b"
   * </pre>
   *
   * <p>A blank line stays blank in Emacs, and becomes an item to write here. The last three cases
   * are orgami's own too: Emacs makes items of these lines.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Buy mi|lk\n>- Buy mi|lk\n",
        "  Buy mi|lk\n>  - Buy mi|lk\n",
        "|\n>- |\n",
        "|>- |",
        "  |\n>  - |\n",
        "Words.\n\n|\nMore.\n>Words.\n\n- |\nMore.\n",
        "- Buy mi|lk\n>Buy mi|lk\n",
        "- [ ] Buy mi|lk\n>[ ] Buy mi|lk\n",
        "1. Buy mi|lk\n>Buy mi|lk\n",
        "-   Buy mi|lk\n>Buy mi|lk\n",
        "  - [ ] Buy mi|lk\n>  [ ] Buy mi|lk\n",
        "- |\n>|\n",
        "+ Eggs\nBuy mi|lk\n>+ Eggs\n- Buy mi|lk\n",
        "1. Eggs\nBuy mi|lk\n>1. Eggs\n- Buy mi|lk\n",
        "- Eggs\n  si|x\n>- Eggs\n  - si|x\n",
        "- Eg|gs\n  six\n>Eg|gs\n  six\n",
        "1. a\n2. x|\n3. b\n>1. a\nx|\n3. b\n",
        "* Buy mi|lk\n>* Buy mi|lk\n",
        "| a|\n>| a|\n",
        "#+begin_src sh\nl|s\n#+end_src\n>#+begin_src sh\nl|s\n#+end_src\n"
      })
  void aLineBecomesAnItemAndAnItemALine(String both) {
    becomes(CommandId.TOGGLE_ITEM, both);
  }

  /** The text and its caret before and after. */
  private void becomes(CommandId command, String both) {
    String wanted = both.substring(both.indexOf('>') + 1);
    open(both.substring(0, both.indexOf('>')), "");
    String before = note.text();
    note.run(command);
    int caret = wanted.lastIndexOf('|');
    assertEquals(wanted.substring(0, caret) + wanted.substring(caret + 1), note.text());
    assertEquals(caret, NoteWindow.fx(() -> note.editor().caretInFile()));
    if (!note.text().equals(before)) {
      HeadlessFx.run(note.editor()::undo);
      assertEquals(before, note.text());
    }
  }

  /**
   * The bytes are those of Org 9.8.7, asked in batch. Of text, {@code org-toggle-item} and then
   * {@code C-u org-toggle-checkbox}; of an item without a box, the second one only; of one with a
   * box, {@code org-toggle-checkbox}:
   *
   * <pre>
   * "x" -> "- [ ] x"      "  x" -> "  - [ ] x"        "+ a\nx" -> "+ a\n- [ ] x"
   * "- x" -> "- [ ] x"    "-   x" -> "- [ ] x"        "1. x" -> "1. [ ] x"
   * "- " -> "- [ ] "      "- a :: b" -> "- [ ] a :: b"
   * "- [ ] x" -> "- [X] x"                            "- [X] x" -> "- [ ] x"
   * "- p [1/1]\n  - [X] a\n  - b" -> "- p [1/2]\n  - [X] a\n  - [ ] b"
   * "- [X] p\n  - [X] a\n  b" -> "- [-] p\n  - [X] a\n  - [ ] b"
   * </pre>
   *
   * <p>The caret goes after the box. In Emacs a blank line stays blank; here it becomes an item to
   * write. A heading stays, where Emacs makes an item of it.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Buy mi|lk\n>- [ ] Buy mi|lk\n",
        "|Buy milk\n>- [ ] |Buy milk\n",
        "  Buy mi|lk\n>  - [ ] Buy mi|lk\n",
        "+ Eggs\nBuy mi|lk\n>+ Eggs\n- [ ] Buy mi|lk\n",
        "- Buy mi|lk\n>- [ ] Buy mi|lk\n",
        "|- Buy milk\n>- [ ] |Buy milk\n",
        "-   Buy mi|lk\n>- [ ] Buy mi|lk\n",
        "1. Buy mi|lk\n>1. [ ] Buy mi|lk\n",
        "- |\n>- [ ] |\n",
        "- a :: b|\n>- [ ] a :: b|\n",
        "- [ ] Buy mi|lk\n>- [X] Buy mi|lk\n",
        "- [X] Buy mi|lk\n>- [ ] Buy mi|lk\n",
        "- p [1/1]\n  - [X] a\n  - b|\n>- p [1/2]\n  - [X] a\n  - [ ] b|\n",
        "- [X] p\n  - [X] a\n  b|\n>- [-] p\n  - [X] a\n  - [ ] b|\n",
        "|\n>- [ ] |\n",
        "Words.\n\n|>Words.\n\n- [ ] |",
        "* Buy mi|lk\n>* Buy mi|lk\n",
        "* Buy mi|lk\n- [ ] One\n>* Buy mi|lk\n- [ ] One\n",
        "| a|\n>| a|\n",
        "#+begin_src sh\nl|s\n#+end_src\n>#+begin_src sh\nl|s\n#+end_src\n"
      })
  void aLineGetsABoxOrItsBoxIsChecked(String both) {
    becomes(CommandId.MAKE_CHECKBOX, both);
  }

  @Test
  void theTimeIsWrittenAtTheCaret() {
    open("At | we left.\n", "");
    note.run(CommandId.INSERT_TIME);
    String time = note.text().substring(3, 8);
    assertTrue(Pattern.matches("[0-2]\\d:[0-5]\\d", time));
    assertEquals("At " + time + " we left.\n", note.text());
    assertEquals(8, note.caret().column());
  }
}
