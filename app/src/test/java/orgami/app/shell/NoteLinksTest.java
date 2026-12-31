package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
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
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Findings;
import orgami.app.note.LinkSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.store.WritePolicy;

/** The links of the note editor. No test opens one: a recorder takes what would be opened. */
@ExtendWith(HeadlessFx.class)
class NoteLinksTest {
  private static final String OTHER =
      """
      #+title: Shelves

      Before the entries, <<spot>> here.
      * Oak
      :PROPERTIES:
      :ID: oak-1
      :CUSTOM_ID: tree
      :END:
      Strong wood.
      ** Acorn
      Small.
      * Pine
      Soft wood.
      """;

  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000001");

  @TempDir private Path directory;
  private final List<URI> opened = new CopyOnWriteArrayList<>();
  private TestWorkspace files;
  private Path other;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    other = files.write("sub/b.org", OTHER);
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void open(String text, String settings) {
    open(text, settings, Messages.Language.ENGLISH);
  }

  /** Opens a whole file in the editor. */
  private void open(String text, String settings, Messages.Language language) {
    note = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), settings, language);
    HeadlessFx.run(() -> {
      note.workbench.setLinkOpener(opened::add);
      note.workbench.links().setIdentifiers(() -> NEW);
      note.workbench.edit(
          Passage.wholeFile(
              note.session.stateProperty().get().content().outline(note.file).orElseThrow()));
    });
    HeadlessFx.awaitLayout(note.scene);
  }

  private void caretAt(String text, int after) {
    select(text, after, after);
  }

  private void select(String text) {
    select(text, 0, text.length());
  }

  private void select(String text, int from, int to) {
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      int start = control.text().indexOf(text);
      assertTrue(start >= 0, "there");
      control.select(
          control.document().pointAt(start + from), control.document().pointAt(start + to));
    });
  }

  private String told() {
    return NoteWindow.fx(() ->
        note.control().lookup(".editor-prompt") instanceof Label label && label.getText() != null
            ? label.getText()
            : "");
  }

  private void awaitTold(String key, Object... arguments) {
    String text = note.messages.text(key, arguments);
    HeadlessFx.waitUntil("told " + key, () -> told().equals(text));
  }

  private Optional<Passage> passage() {
    return NoteWindow.fx(() -> note.editor().passage());
  }

  private void press(KeyCode code, String typed, boolean control) {
    HeadlessFx.run(() -> {
      note.control()
          .fireEvent(
              new KeyEvent(
                  KeyEvent.KEY_PRESSED,
                  KeyEvent.CHAR_UNDEFINED,
                  "",
                  code,
                  false,
                  control,
                  false,
                  false));
      if (!typed.isEmpty()) {
        note.control()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_TYPED,
                    typed,
                    "",
                    KeyCode.UNDEFINED,
                    false,
                    control,
                    false,
                    false));
      }
    });
  }

  // --- Following -------------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      value = {
        "[[id:oak-1]], Oak, 0",
        "[[file:sub/b.org::#tree][a tree]], Oak, 0",
        "[[file:sub/b.org::*Pine]], Pine, 0",
        "<file:sub/b.org>, , 0",
        "file:sub/b.org, , 0",
        "[[file:sub/b.org::spot]], , 38",
        "[[file:sub/b.org::11]], Acorn, 0",
      })
  void aLinkGoesToItsPlaceInTheEditor(String link, String title, int caret) {
    open("* One\nSee " + link + " now.\n", "");
    caretAt(link, 3);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil(
        "other file", () -> passage().filter(one -> one.path().equals(other)).isPresent());
    assertEquals(
        Optional.ofNullable(title), passage().orElseThrow().entry().map(entry -> entry.title()));
    assertEquals(
        caret,
        NoteWindow.fx(
            () -> note.control().document().offsetOf(note.control().selection().caret())));
    assertTrue(opened.isEmpty());
    note.assertFile("* One\nSee " + link + " now.\n");
  }

  /** Lines, headlines and targets that are typed count as they do once they are saved. */
  @ParameterizedTest
  @CsvSource({"[[*New]], New, 0", "[[here]], New, 5", "[[near:Pine]], Pine, 0"})
  void aLinkOfATextThatIsNotSavedGoesWhereItWillOnceItIs(String link, String title, int caret) {
    open("* One\nSee this now.\n", "");
    note.replace(
        "* One\nSee this now.\n",
        "#+LINK: near file:sub/b.org::*\n* One\nSee " + link + " now.\n* New\nText <<here>>.\n");
    caretAt(link, 3);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil(
        "entry",
        () ->
            passage()
                .flatMap(Passage::entry)
                .filter(entry -> entry.title().equals(title))
                .isPresent());
    assertEquals(
        caret,
        NoteWindow.fx(
            () -> note.control().document().offsetOf(note.control().selection().caret())));
    HeadlessFx.waitUntil("saved", () -> files.read(note.file).contains("* New\n"));
  }

  @Test
  void anAbbreviationIsOpenedAndToldInFull() {
    open(
        "#+LINK: find https://example.org/?q=%h\n#+LINK: run shell:\n#+LINK: lisp %(message)\n"
            + "* One\n[[find:a b]] [[run:touch x]] [[lisp:x]]\n",
        "");
    caretAt("[[find:", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.opened", "https://example.org/?q=a%20b");
    assertEquals(List.of(URI.create("https://example.org/?q=a%20b")), opened);

    caretAt("[[run:", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.code", "shell");
    caretAt("[[lisp:", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.computed-abbreviation");
    assertEquals(1, opened.size());
  }

  /** The file that is taken for the one that is named is told, in its own text. */
  @Test
  void aFileWhoseNameDiffersByCapitalsIsOpenedAndTold() {
    open("* One\n[[file:SUB/B.org::*Pine]] [[file:sub/b.org::*Oak]]\n", "");
    caretAt("[[file:SUB", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.other-name", "b.org");
    assertEquals("Pine", passage().orElseThrow().entry().orElseThrow().title());
  }

  @Test
  void whatIsTypedIsSavedBeforeTheEditorIsLeft() {
    open("* One\nSee [[id:oak-1]] now.\n", "");
    note.replace("now", "later");
    caretAt("[[id:oak-1]]", 2);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil(
        "other file", () -> passage().filter(one -> one.path().equals(other)).isPresent());
    note.assertFile("* One\nSee [[id:oak-1]] later.\n");
  }

  @Test
  void aLinkOfTheSameTextThatWasTypedAboveItsTargetGoesThere() {
    open("* One\nSee [[Two]] now.\n* Two\nHere is <<it>>.\n", "");
    note.replace("[[Two]]", "well before that, on\nlines of their own, [[it]]");
    caretAt("[[it]]", 2);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil("entry", () -> passage().flatMap(Passage::entry).isPresent());
    assertEquals("Two", passage().orElseThrow().entry().orElseThrow().title());
    assertEquals(
        "Here is ".length(),
        NoteWindow.fx(
            () -> note.control().document().offsetOf(note.control().selection().caret())));
  }

  @Test
  void aLinkToTheEntryThatIsTypedInGoesToItsStart() {
    open("* One\nSee [[One]] now.\n", "");
    note.replace("now", "later");
    caretAt("[[One]]", 2);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil("entry", () -> passage().flatMap(Passage::entry).isPresent());
    note.assertFile("* One\nSee [[One]] later.\n");
    assertEquals("See [[One]] later.\n", note.text());
  }

  @ParameterizedTest
  @CsvSource({
    "https://example.org/a?b=c#d, https://example.org/a?b=c#d",
    "http://example.org, http://example.org",
    "[[https://example.org/a b][words]], https://example.org/a%20b",
    "[[HTTPS://example.org/é]], https://example.org/%C3%A9",
    "[[mailto:a@example.org]], mailto:a@example.org",
    "[[mailto:a@example.org?cc=b@example.org&subject=x y][write]],"
        + "mailto:a@example.org?cc=b@example.org&subject=x%20y",
  })
  void anAddressIsHandedOver(String link, String address) {
    open("* One\nSee " + link + " now.\n", "");
    caretAt(link, 3);

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil("opened", () -> !opened.isEmpty());
    assertEquals(List.of(URI.create(address)), opened);
    awaitTold("editor.link.opened", address);
  }

  @ParameterizedTest
  @CsvSource({
    "[[shell:touch x]], editor.link.code, shell",
    "[[SHELL:touch x]], editor.link.code, shell",
    "[[elisp:(message \"x\")]], editor.link.code, elisp",
    "[[ftp://example.org/x]], editor.link.other-type, ftp",
    "[[doi:10.1000/182]], editor.link.other-type, doi",
    "[[attachment:x.pdf]], editor.link.attached.missing, x.pdf",
    "[[attachment:../../x.pdf]], editor.link.attached.outside, ../../x.pdf",
    "[[docview:x.pdf]], editor.link.other-type, docview",
    "[[info:org]], editor.link.other-type, info",
    "[[help:car]], editor.link.other-type, help",
    "[[https:nothing]], editor.link.no-address, ",
    "[[http:///x]], editor.link.no-address, ",
    "[[FILE://host/path]], editor.link.outside-workspace.named, //host/path",
    "[[https://good.example@evil.example/][good]], editor.link.name-before-host, evil.example",
    "[[mailto:a@example.org?subject=x&%41ttach=/etc/hosts][write]], editor.link.attachment, ",
    "[[id:nobody]], editor.link.no-such-id, ",
    "[[#nobody]], editor.link.no-such-custom-id, ",
    "[[*Nobody]], editor.link.no-such-heading, ",
    "[[file:sub/b.org::/x/]], editor.link.unsupported-search, ",
  })
  void whatOrgamiDoesNotOpenIsRefusedWithItsReason(String link, String key, String type) {
    open("* One\nSee " + link + " now.\n", "");
    caretAt(link, 3);

    note.run(CommandId.FOLLOW_LINK);

    // Two slashes are one, but for Windows a machine and a folder that it shares.
    awaitTold(key, "//host/path".equals(type) ? Path.of(type) : type);
    assertTrue(opened.isEmpty());
    assertEquals(note.file, passage().orElseThrow().path());
  }

  /** With a folder for notes the note is offered: NotebookTest. */
  @Test
  void withoutAFolderForNotesANameIsOneOfTheFile() {
    open("* One\nSee [[nobody]] now.\n", "[notes]\nroots = []\n");
    caretAt("[[nobody]]", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.no-such-target");
  }

  /** The sentence sends the user to the list of problems, which has them. */
  @Test
  void whatMakesALinkAmbiguousIsInTheListOfProblems() {
    String text =
        "* One\n:PROPERTIES:\n:ID: ash-1\n:END:\nSee [[id:ash-1]] now.\n"
            + "* Two\n:PROPERTIES:\n:ID: ASH-1\n:END:\n";
    open(text, "");
    caretAt("[[id:ash-1]]", 3);

    note.run(CommandId.FOLLOW_LINK);

    awaitTold("editor.link.duplicate-id");
    note.run(CommandId.SHOW_DIAGNOSTICS);
    List<Findings.Target> places =
        List.of(
            new Findings.InFile(note.file, OptionalInt.of(text.indexOf("ash-1"))),
            new Findings.InFile(note.file, OptionalInt.of(text.indexOf("ASH-1"))));
    HeadlessFx.waitUntil(
        "both in the list",
        () ->
            note.workbench.diagnostics().panel().findings().groups().stream()
                .filter(group -> group.kind() == Findings.Kind.DUPLICATE_ID)
                .flatMap(group -> group.findings().stream())
                .map(Findings.Finding::target)
                .toList()
                .equals(places));
  }

  /** What the text of a link says is not where it goes: the sentence has the address itself. */
  @Test
  void theHostOfAnAddressIsTold() {
    open(
        "* One\n[[https://\u0430pple.example/][https://apple.example/]]"
            + " [[https://example.org/"
            + "a".repeat(500)
            + "][long]]\n",
        "");
    caretAt("[[https://\u0430", 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.opened", "https://xn--pple-43d.example/");

    caretAt("[[https://example", 3);
    note.run(CommandId.FOLLOW_LINK);
    String long160 = ("https://example.org/" + "a".repeat(500)).substring(0, 160);
    awaitTold("editor.link.opened", long160 + "\u2026");
    assertEquals(2, opened.size());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[file:///etc/hosts]]",
        "[[file:/etc/hosts]]",
        "[[file://host/etc/hosts]]",
        "[[/etc/hosts]]",
        "file:///etc/hosts",
        "<file:///etc/hosts>"
      })
  void aFileOfTheSystemIsRefusedWithItsPath(String link) {
    open("* One\nSee " + link + " now.\n", "");
    caretAt(link, 3);
    note.run(CommandId.FOLLOW_LINK);
    HeadlessFx.waitUntil(
        "refused",
        () ->
            told().contains(TestWorkspace.shown("/etc/hosts"))
                && told()
                    .endsWith(
                        note.messages.text("editor.link.outside-workspace.named", "").strip()));
    assertTrue(opened.isEmpty());
  }

  @Test
  void aFileOutsideTheWorkspaceIsNeverOpened() {
    Path outside = directory.resolve("outside.org");
    files.write(outside, "* Out\n".getBytes(StandardCharsets.UTF_8));
    String above = "[[file:../outside.org]]";
    String missing = "[[file:nobody.org]]";
    open("* One\n" + above + " " + missing + " [[file:" + outside + "]]\n", "");
    caretAt(above, 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.outside-workspace.named", outside);

    caretAt("[[file:" + outside, 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.outside-workspace.named", outside);

    caretAt(missing, 3);
    note.run(CommandId.FOLLOW_LINK);
    awaitTold("editor.link.not-a-workspace-file.named", files.root().resolve("nobody.org"));
    assertTrue(opened.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+begin_src sh\necho [[https://example.org]]\n#+end_src\n",
        "=[[https://example.org]]=\n",
        ": [[https://example.org]]\n"
      })
  void whatIsNoLinkForOrgIsNone(String text) {
    open("* One\n" + text, "");
    caretAt("[[https", 3);

    note.run(CommandId.FOLLOW_LINK);

    awaitTold("editor.link.none");
    assertTrue(opened.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "* One\n# see https://example.org\n",
        "* https://example.org\n",
        "* One\n| a | https://example.org | b |\n",
        "* One\n- https://example.org :: a term\n",
        "* One\n:PROPERTIES:\n:URL: https://example.org\n:END:\n",
        "https://example.org",
      })
  void aLinkIsFoundWhereverItIsAndAtItsEnd(String text) {
    open(text, "");
    caretAt("https://example.org", "https://example.org".length());

    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil("opened", () -> !opened.isEmpty());
    assertEquals(List.of(URI.create("https://example.org")), opened);
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void eachMapHasAKeyToFollowALink(Keymap keymap) {
    open("* One\nhttps://example.org\n", "[editor]\nkeymap = \"" + keymap.word() + "\"\n");
    caretAt("https://example.org", 3);

    switch (keymap) {
      case MACOS -> note.run(CommandId.FOLLOW_LINK);
      case EMACS -> {
        press(KeyCode.C, "", true);
        press(KeyCode.O, "", true);
      }
      case VIM -> note.typeKeys("gx");
    }

    HeadlessFx.waitUntil("opened", () -> !opened.isEmpty());
    assertEquals("* One\nhttps://example.org\n", note.text());
  }

  @Test
  void aClickWithCommandFollowsALinkAndAPlainOneDoesNot() {
    open("https://example.org\nPlain words here.\n", "");
    HeadlessFx.run(() -> note.control().moveTo(note.control().document().end()));
    var caret = note.caret();

    click(0, 5, true);
    HeadlessFx.waitUntil("opened", () -> opened.size() == 1);
    assertEquals(caret, note.caret());

    click(0, 5, false);
    assertEquals(0, note.caret().line());
    // Beside a link it is a click like another.
    click(1, 5, true);
    assertEquals(1, note.caret().line());
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(1, opened.size());
  }

  private void click(int line, int column, boolean command) {
    EditorControl control = note.control();
    var before = NoteWindow.fx(control::selection);
    HeadlessFx.run(() -> control.moveTo(new TextPoint(line, column)));
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(() -> {
      Node caret = control.caretPlace();
      Point2D scene =
          caret.localToScene(
              caret.getLayoutBounds().getCenterX(), caret.getLayoutBounds().getCenterY());
      control.select(before.anchor(), before.caret());
      for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
        control.fireEvent(
            new MouseEvent(
                type,
                scene.getX(),
                scene.getY(),
                scene.getX(),
                scene.getY(),
                MouseButton.PRIMARY,
                1,
                false,
                command && !HostKeys.COMMAND,
                false,
                command && HostKeys.COMMAND,
                type == MouseEvent.MOUSE_PRESSED,
                false,
                false,
                false,
                false,
                true,
                new PickResult(control, scene.getX(), scene.getY())));
      }
    });
  }

  @Test
  void aLinkOfAFileThatCannotBeWrittenIsFollowed() {
    files.write("old.org_archive", "* Gone\nSee https://example.org\n");
    open("* One\n", "");
    Path archive = files.root().resolve("old.org_archive");
    var outline = note.session.stateProperty().get().content().outline(archive);
    HeadlessFx.run(() -> note.workbench.edit(Passage.wholeFile(outline.orElseThrow())));
    HeadlessFx.waitUntil(
        "archive", () -> passage().filter(one -> one.path().equals(archive)).isPresent());
    assertFalse(NoteWindow.fx(() -> note.editor().isWritable()));
    caretAt("https://example.org", 3);

    assertFalse(note.isEnabled(CommandId.INSERT_LINK));
    note.run(CommandId.FOLLOW_LINK);

    HeadlessFx.waitUntil("opened", () -> !opened.isEmpty());
  }

  // --- New links -------------------------------------------------------------

  private LinkSheet sheet() {
    return NoteWindow.fx(() -> (LinkSheet) note.scene.getRoot().lookup(".link-sheet"));
  }

  private void find(String typed) {
    note.run(CommandId.INSERT_LINK);
    HeadlessFx.waitUntil("sheet", () -> sheet() != null);
    HeadlessFx.run(() -> sheet().field().setText(typed));
    HeadlessFx.waitUntil("places", () -> !sheet().isSearching());
  }

  private void choose() {
    HeadlessFx.run(() ->
        sheet()
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
    HeadlessFx.waitUntil("sheet closed", () -> sheet() == null);
  }

  private void link(String typed) {
    find(typed);
    choose();
  }

  private void awaitText(String expected) {
    HeadlessFx.waitUntil("text", () -> note.text().equals(expected));
  }

  @Test
  void theSelectedWordsBecomeTheTextOfTheLinkInOneStep() {
    open("* One\nSee these words now.\n", "[ids]\nlink_with_id = false\n");
    select("these words");

    find("pine");
    LinkSheet sheet = sheet();
    assertEquals("Pine", NoteWindow.fx(() -> sheet.rows().getFirst().name()));
    assertEquals(
        TestWorkspace.shown("sub/b.org"), NoteWindow.fx(() -> sheet.rows().getFirst().note()));
    assertEquals("these words", NoteWindow.fx(() -> sheet.shown().getText()));
    choose();

    awaitText("* One\nSee [[file:sub/b.org::*Pine][these words]] now.\n");
    HeadlessFx.run(note.editor()::undo);
    assertEquals("* One\nSee these words now.\n", note.text());
    assertEquals(OTHER, files.read(other));
  }

  @Test
  void aLinkToAFileOrToAnEntryWithoutWordsShowsItsTitle() {
    open("* One\nSee .\n* Two\n", "[ids]\nlink_with_id = false\n");
    caretAt("See ", 4);

    link("file:sub");
    awaitText("* One\nSee [[file:sub/b.org][Shelves]].\n* Two\n");
    link("*two");

    awaitText("* One\nSee [[file:sub/b.org][Shelves]][[*Two][Two]].\n* Two\n");
  }

  @Test
  void thePathsOfTheListHaveTheOutline() {
    open("* One\n", "");
    find("acorn");
    assertEquals(
        TestWorkspace.shown("sub/b.org › Oak"),
        NoteWindow.fx(() -> sheet().rows().getFirst().note()));
    HeadlessFx.run(() ->
        sheet()
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false)));
    HeadlessFx.waitUntil("sheet closed", () -> sheet() == null);
    assertEquals("* One\n", note.text());
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
  }

  @Test
  void anIdentifierIsWrittenFirstAsAChangeOfItsOwn() {
    open("* One\nSee .\n", "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);

    link("pine");

    awaitText("* One\nSee [[id:" + NEW + "][Pine]].\n");
    assertEquals(
        OTHER.replace("* Pine\n", "* Pine\n:PROPERTIES:\n:ID:       " + NEW + "\n:END:\n"),
        files.read(other));
    // The text of the editor is not saved by that.
    note.assertFile("* One\nSee .\n");
    // An entry that has one gets no other.
    link("oak");
    awaitText("* One\nSee [[id:" + NEW + "][Pine]][[id:oak-1][Oak]].\n");
  }

  @Test
  void anIdentifierOfTheSameFileMovesThePlaceOfTheLink() {
    open("* Two\nHere.\n* One\nSee .\n", "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);

    link("two");

    String drawer = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n";
    awaitText("* Two\n" + drawer + "Here.\n* One\nSee [[id:" + NEW + "][Two]].\n");
    note.assertFile("* Two\n" + drawer + "Here.\n* One\nSee .\n");
  }

  /** Each {@code |} is a place of the caret; the link goes there, whatever the drawer moves. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "|* Two\nHere.\n* One\nSee.\n",
        "* Two|\nHere.\n* One\nSee.\n",
        "* Two\n|Here.\n* One\nSee.\n",
        "* Two\nHe|re.\n* One\nSee.\n",
        "* Two\n|* One\nSee.\n",
        "* Two\nSCHEDULED: <2026-12-02 Wed>\n|Here.\n* One\n",
        "* Two\n:PROPERTIES:\n:X: 1\n:END:\n|Here.\n* One\n",
        "* One\nSee.|\n* Two\nHere.\n",
        "* One\nSee.\n* Two|",
        "* One\nSee |.\n* Two"
      })
  void theLinkIsWhereTheUserAskedThoughADrawerWasAdded(String marked) {
    int caret = marked.indexOf('|');
    String text = marked.replace("|", "");
    open(text, "[ids]\nlink_with_id = true\n");
    HeadlessFx.run(() -> note.editor().moveTo(caret));

    link("two");

    String target = "[[id:" + NEW + "][Two]]";
    HeadlessFx.waitUntil("link", () -> note.text().contains(target));
    // Without the link it is the file, byte by byte, and the file is the old one and a drawer.
    String written = files.read(note.file);
    assertEquals(written, note.text().replace(target, ""));
    String id = ":ID:       " + NEW + "\n";
    assertTrue(written.contains(id));
    assertEquals(
        text.stripTrailing(),
        written.replace(id, "").replace(":PROPERTIES:\n:END:\n", "").stripTrailing());
    // What is on each side of the caret is what was there.
    int at = note.text().indexOf(target);
    String left = text.substring(text.lastIndexOf('\n', caret - 1) + 1, caret);
    int end = text.indexOf('\n', caret);
    String right = text.substring(caret, end < 0 ? text.length() : end);
    String line = note.text().lines().filter(one -> one.contains(target)).findFirst().orElseThrow();
    assertEquals(left + target + right, line);
    assertTrue(at > 0 || caret == 0);
    // Undo takes the link away and leaves the identifier, which the file has.
    HeadlessFx.run(note.editor()::undo);
    assertEquals(written, note.text());
  }

  @Test
  void theFoldsStayWhenAnIdentifierIsAdded() {
    open("* Two\nHere.\n* One\nSee .\n* Three\nHidden.\n", "[ids]\nlink_with_id = true\n");
    HeadlessFx.run(() -> note.control().document().fold(4, 5));
    caretAt("See ", 4);

    link("two");

    HeadlessFx.waitUntil("link", () -> note.text().contains("See [[id:" + NEW + "][Two]]."));
    assertEquals(
        List.of("* Three"),
        NoteWindow.fx(() ->
            note.control().document().foldHeaders().stream()
                .map(note.control().document()::line)
                .toList()));
  }

  /** Another program works on the files while the sheet is open. */
  @Test
  void anEntryThatIsGoneBeforeTheAnswerGetsNoLink() {
    open("* One\nSee .\n", "[ids]\nlink_with_id = false\n");
    caretAt("See ", 4);
    find("pine");
    files.write(other, "* Other\n".getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, other);
    choose();

    awaitTold("editor.link.gone");
    assertEquals("* One\nSee .\n", note.text());
  }

  @ParameterizedTest
  @ValueSource(strings = {"pine", "b.org"})
  void aFileThatIsGoneBeforeTheAnswerGetsNoLink(String typed) throws java.io.IOException {
    open("* One\nSee .\n", "[ids]\nlink_with_id = false\n");
    caretAt("See ", 4);
    find(typed);
    java.nio.file.Files.delete(other);
    note.session.refresh();
    HeadlessFx.waitUntil(
        "gone", () -> note.session.stateProperty().get().content().outline(other).isEmpty());
    choose();

    awaitTold("editor.link.gone");
    assertEquals("* One\nSee .\n", note.text());
  }

  @Test
  void anEntryThatHasOnlyMovedIsLinked() {
    open("* One\nSee .\n", "[ids]\nlink_with_id = false\n");
    caretAt("See ", 4);
    find("pine");
    files.write(other, ("* New\nWords.\n" + OTHER).getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, other);
    choose();

    awaitText("* One\nSee [[file:sub/b.org::*Pine][Pine]].\n");
  }

  /** Another program has changed the file: where the user wanted the link is not certain. */
  @Test
  void aPlaceThatIsNotCertainGetsNoLinkAndNoIdentifier() {
    open("* Two\nHere.\n* One\nSee .\n", "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);
    find("two");
    String other = "* Two\nHere.\n* One\nI see .\n";
    files.write(note.file, other.getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, note.file);
    awaitText(other);

    choose();

    awaitTold("editor.link.moved");
    assertEquals(other, note.text());
    note.assertFile(other);
  }

  @Test
  void aTextIsSavedBeforeItsFileGetsAnIdentifier() {
    open("* Two\nHere.\n* One\nSee this", "[ids]\nlink_with_id = true\n");
    note.replace("Here", "There");
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      int at = control.text().indexOf("this");
      control.select(control.document().pointAt(at), control.document().pointAt(at + 4));
    });

    link("two");

    HeadlessFx.waitUntil("link", () -> note.text().contains("[[id:"));
    String saved = note.text().replaceAll("\\[\\[id:.*]\\[this]]", "this");
    assertTrue(note.text().endsWith("There.\n* One\nSee " + linkOf(note.text()) + "\n"));
    note.assertFile(saved);
    assertTrue(saved.startsWith("* Two\n:PROPERTIES:\n:ID: "), saved);
    assertEquals(List.of(), banners());
  }

  /** The identifier of the drawer is that of the link. */
  private static String linkOf(String text) {
    String id = text.substring(text.indexOf(":ID:") + 4, text.indexOf("\n:END:")).strip();
    return "[[id:" + id + "][this]]";
  }

  @Test
  void anIdentifierDoesNotChangeAFileWhoseTextCannotBeSaved() {
    String text = "* Two\nHere.\n* One\nSee .\n";
    open(text, "[ids]\nlink_with_id = true\n[safety]\ndry_run = true\n");
    note.replace("Here", "There");
    caretAt("See ", 4);

    link("two");

    awaitTold("editor.link.save-first");
    assertEquals(text.replace("Here", "There"), note.text());
    note.assertFile(text);
  }

  private List<Banner> banners() {
    return NoteWindow.fx(() -> note.window.banners().banners());
  }

  @Test
  void aRefusedIdentifierMakesNoLink() {
    WritePolicy.Reason held = new WritePolicy.Reason("test.held", "", Optional.empty());
    var holds = new java.util.concurrent.atomic.AtomicBoolean(true);
    files.policy =
        _ ->
            (path, _) ->
                holds.get() && path.equals(other)
                    ? new WritePolicy.Answer.Refuse(List.of(held))
                    : new WritePolicy.Answer.Allow();
    open("* One\nSee .\n", "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);

    link("pine");

    HeadlessFx.waitUntil("told", () -> !told().isEmpty());
    assertTrue(
        told().startsWith(note.messages.text("editor.link.no-identifier", "").strip()), "reason");
    assertEquals("* One\nSee .\n", note.text());
    assertEquals(OTHER, files.read(other));

    // The banner is the one of any change that is refused: it names the file and the entry.
    HeadlessFx.waitUntil("banner", () -> banners().size() == 1);
    Banner banner = banners().getFirst();
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    assertEquals(
        note.messages.text("write.refused.title", TestWorkspace.shown("sub/b.org")),
        banner.title());
    assertEquals(Banner.Subject.Kind.WRITE, banner.subject().kind());
    assertEquals("ensure-id", banner.subject().concern().operation());
    assertEquals(
        List.of("Pine"),
        banner.subject().concern().entries().stream()
            .map(one -> one.entry().info().title())
            .toList());
    assertTrue(banner.about().contains("Pine"));

    holds.set(false);
    link("pine");
    HeadlessFx.waitUntil("linked", () -> note.text().contains("[[id:"));
    HeadlessFx.waitUntil("settled", () -> banners().isEmpty());
  }

  @Test
  void aDryRunShowsTheIdentifierAndMakesNoLink() {
    open("* One\nSee .\n", "[ids]\nlink_with_id = true\n[safety]\ndry_run = true\n");
    caretAt("See ", 4);

    link("pine");

    awaitTold("editor.link.dry-run");
    note.awaitSaid("write.dry-run.title");
    assertEquals("* One\nSee .\n", note.text());
    assertEquals(OTHER, files.read(other));
  }

  @Test
  void aLinkWithABarIsRefusedInATable() {
    files.write("sub/c.org", "* This | that\n");
    String table = "* One\n| a | words |\n";
    open(table, "[ids]\nlink_with_id = false\n");
    select("words");

    find("that");
    HeadlessFx.run(() -> sheet().shown().setText("x"));
    choose();
    awaitTold("editor.link.bar");
    assertEquals(table, note.text());

    link("pine");
    awaitText("* One\n| a | [[file:sub/b.org::*Pine][words]] |\n");
  }

  @Test
  void aLinkIsNotWrittenInAnotherOne() {
    open("* One\nSee [[id:oak-1][the oak]] now.\n", "");
    caretAt("the oak", 3);
    note.run(CommandId.INSERT_LINK);
    awaitTold("editor.link.inside");
    select("See [[id:oak-1][the oak]] now");
    note.run(CommandId.INSERT_LINK);
    awaitTold("editor.link.inside");
    assertTrue(sheet() == null);
  }

  /** The user has the identifier written from the banner: the sentence is about that then. */
  @ParameterizedTest
  @CsvSource({"pine, Pine", "two, Two"})
  void anIdentifierThatIsWrittenAnywayLeavesTheLinkToTheUser(String typed, String title) {
    WritePolicy.Reason held = new WritePolicy.Reason("test.held", "", Optional.empty());
    files.policy = _ -> (_, _) -> new WritePolicy.Answer.Refuse(List.of(held));
    open("* Two\nHere.\n* One\nSee .\n", "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);
    link(typed);
    HeadlessFx.waitUntil(
        "refused",
        () -> told().startsWith(note.messages.text("editor.link.no-identifier", "").strip()));

    note.press("write.anyway");

    awaitTold("editor.link.identifier-later");
    Path target = title.equals("Two") ? note.file : other;
    assertTrue(files.read(target).contains(":ID:       " + NEW + "\n"));
    assertFalse(note.text().contains("[["));
    HeadlessFx.waitUntil(
        "settled",
        () -> banners().stream().map(Banner::tone).toList().equals(List.of(Banner.Tone.WARNING)));

    // The identifier is there: the link needs no other change now.
    HeadlessFx.waitUntil(
        "taken", () -> !title.equals("Two") || note.text().equals(files.read(note.file)));
    caretAt("See ", 4);
    link(typed);
    awaitText(note.text().replace("See .", "See [[id:" + NEW + "][" + title + "]]."));
  }

  // --- Line endings and composition ------------------------------------------

  /** The text with the break of its last line, which each write adds. */
  private static String ended(String text) {
    return text.endsWith("\n") ? text : text + "\n";
  }

  /** Only the lines of the identifier are new, in the file and in the editor. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "* Two\r\nHere.\r\n* One\r\nSee .\r\n",
        "* Two\r\nHere.\n* One\r\nSee .\n",
        "* Two\nHere.\r\n* One\nSee .\r\nx\n",
        "* Two\nHere\rthere.\r\n* One\r\nSee .",
        "* Two\nHere.\n* One\nSee .",
        "* Two\r\n:PROPERTIES:\r\n:A: 1\n:END:\r\nHere.\n* One\nSee .\r\n",
      })
  void theLineEndingsStayWhenAnIdentifierIsAdded(String text) {
    open(text, "[ids]\nlink_with_id = true\n");
    caretAt("See ", 4);

    link("two");

    String target = "[[id:" + NEW + "][Two]]";
    HeadlessFx.waitUntil("link", () -> note.text().contains(target));
    String written = files.read(note.file);
    assertEquals(written, note.text().replace(target, ""));
    assertTrue(note.text().contains("See " + target + "."));
    var lines =
        orgami.orgcore.edit.LineDiff.between(
                orgami.orgcore.text.SourceText.of(ended(text)),
                orgami.orgcore.text.SourceText.of(written))
            .lines();
    assertTrue(
        lines.stream().noneMatch(line -> line.kind() == orgami.orgcore.edit.LineDiff.Kind.REMOVED));
    List<String> added =
        lines.stream()
            .filter(line -> line.kind() == orgami.orgcore.edit.LineDiff.Kind.ADDED)
            .map(orgami.orgcore.edit.LineDiff.Line::text)
            .toList();
    assertEquals(3, added.size());
    // Where the two kinds are mixed, a carriage return is a character of its line, as in Emacs.
    String ending = text.replace("\r\n", "").contains("\n") ? "\n" : "\r\n";
    added.forEach(line -> assertEquals(ending, line.replaceAll("[^\r\n]", "")));

    HeadlessFx.run(note.editor()::undo);
    assertEquals(written, note.text());
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
  }

  /** A carriage return alone is a character of its line, and stays beside a link. */
  @ParameterizedTest
  @ValueSource(strings = {"* One\nSee \r", "* One\nSee \rword\nMore.\n", "* One\n\rword\n"})
  void aLinkStandsAfterACarriageReturn(String text) {
    open(text, "[ids]\nlink_with_id = false\n");
    if (text.contains("word")) {
      select("word");
    } else {
      caretAt("\r", 1);
    }
    find("pine");
    choose();
    String target =
        "\r[[file:sub/b.org::*Pine][" + (text.contains("word") ? "word" : "Pine") + "]]";
    awaitText(text.replaceFirst("\r(word)?", java.util.regex.Matcher.quoteReplacement(target)));

    if (text.contains("word")) {
      HeadlessFx.run(note.editor()::undo);
      select("word");
      paste("https://example.org/a\r");
      assertEquals(text.replace("word", "[[https://example.org/a][word]]"), note.text());
    }
  }

  /** No link begins with a line break; if the editor refuses a text all the same, it says so. */
  @Test
  void whatTheEditorRefusesToInsertIsNotThere() {
    open("* One\nSee \rword\n", "");
    caretAt("\r", 1);
    HeadlessFx.run(() -> note.editor().insertLink((_, _, _, place) -> place.insert("\n[[x]]")));

    awaitTold("editor.return.refused");
    assertEquals("* One\nSee \rword\n", note.text());
    assertEquals(
        "* One\nSee \r".length(),
        NoteWindow.fx(
            () -> note.control().document().offsetOf(note.control().selection().caret())));
  }

  private void compose(String composed, String committed) {
    HeadlessFx.run(() ->
        note.control()
            .fireEvent(
                new InputMethodEvent(
                    InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                    composed.isEmpty()
                        ? List.of()
                        : List.of(
                            new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW)),
                    committed,
                    composed.length())));
  }

  /** Neither the command nor its keys end what is composed, nor ask anything. */
  @Test
  void whileATextIsComposedNoLinkIsAskedFor() {
    open("* One\nSee .\n", "[editor]\nkeymap = \"emacs\"\n");
    caretAt("See ", 4);
    compose("\u306b", "");

    note.run(CommandId.INSERT_LINK);
    note.run(CommandId.FOLLOW_LINK);
    press(KeyCode.C, "", true);
    press(KeyCode.L, "", true);
    press(KeyCode.C, "", true);
    press(KeyCode.O, "", true);
    HeadlessFx.awaitLayout(note.scene);

    assertTrue(NoteWindow.fx(() -> note.control().isComposing()));
    assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
    assertEquals("", told());
    assertEquals("* One\nSee .\n", note.text());

    compose("", "\u65e5");
    assertEquals("* One\nSee \u65e5.\n", note.text());
    // The keys of before are not the start of a command now.
    press(KeyCode.C, "", true);
    press(KeyCode.L, "", true);
    HeadlessFx.waitUntil("asked", () -> note.window.sheets().openProperty().get());
  }

  // --- Paste -----------------------------------------------------------------

  private void paste(String text) {
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
      note.control().paste();
    });
  }

  @Test
  void anAddressPastedOverWordsMakesALinkInOneStep() {
    open("* One\nSee these words now.\n", "");
    select(" these words ");

    paste("https://example.org/a\n");

    assertEquals("* One\nSee [[https://example.org/a][these words]] now.\n", note.text());
    HeadlessFx.run(note.editor()::undo);
    assertEquals("* One\nSee these words now.\n", note.text());
  }

  @ParameterizedTest
  @CsvSource({
    "words, two words",
    "words, https://a.org https://b.org",
    "words, shell:ls",
    "words, file:x.org",
    "[[id:oak-1]], https://example.org",
    "id:oak, https://example.org",
    "'words\nmore', https://example.org",
    "code, https://example.org",
    "cell, https://example.org/a|b",
    "'', https://example.org",
  })
  void anyOtherPasteIsPlain(String selected, String pasted) {
    String text =
        "* One\nSee words\nmore [[id:oak-1]].\n#+begin_src sh\ncode\n#+end_src\n| cell |\n";
    open(text, "");
    if (selected.isEmpty()) {
      caretAt("words", 0);
      paste(pasted);
      assertEquals(text.replace("words", pasted + "words"), note.text());
    } else {
      select(selected);
      paste(pasted);
      assertEquals(text.replace(selected, pasted), note.text());
    }
  }

  // --- What it looks like ----------------------------------------------------

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void theSheetIsReadable(Messages.Language language) {
    open("* One\nSee these words now.\n* Oaken door\n", "", language);
    select("these words");
    find("oa");
    HeadlessFx.awaitLayout(note.scene);

    Snapshots.save("link-sheet-" + language.name().toLowerCase(java.util.Locale.ROOT), note.scene);

    // The entry that its title and its identifier find is there once.
    assertEquals(2, NoteWindow.fx(() -> sheet().rows().size()));
  }
}
