package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.UpkeepSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** A task keyword that gets another name in every file, and in the preferences if asked for. */
@ExtendWith(HeadlessFx.class)
class KeywordActionsTest {
  private static final CommandId ID = CommandId.RENAME_KEYWORD;
  private static final String TODO =
      """
      [tags]
      column = 0
      [log]
      done = "time"
      [[todo.sequence]]
      active = ["TODO", "WAIT"]
      done = ["DONE"]
      [todo.keyword.WAIT]
      key = "w"
      log_enter = "note"
      """;

  /** It has its own keywords. */
  private static final String A =
      """
      #+TODO: TODO WAIT(w@/!) | DONE(d!)
      * WAIT A1 :t:
      SCHEDULED: <2026-11-02 Mon +1w>
      :LOGBOOK:
      - State "WAIT"       from "TODO"       [2026-11-01 Sun 10:00]
      :END:
      * TODO A2
      """;

  /** It has those of the preferences. */
  private static final String B = "* WAIT B1\n* DONE B2\n* Later on\n";

  private static final String OLD = "* WAIT Old\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  private void open(String preferences) {
    files.write("b.org", B);
    files.write("old.org_archive", OLD);
    at = EntryWindow.of(files, messages, A, preferences);
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private Command command() {
    return at.window.commands().get(ID);
  }

  private UpkeepSheet ask(String word, String into) {
    at.run(ID);
    HeadlessFx.waitUntil(
        "sheet", () -> at.sheet().filter(UpkeepSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(at.scene);
    UpkeepSheet sheet = (UpkeepSheet) at.sheet().orElseThrow();
    HeadlessFx.run(() -> {
      sheet.word().setValue(word);
      sheet.name().setText(into);
    });
    return sheet;
  }

  private String remark(UpkeepSheet sheet) {
    return HeadlessFx.call(sheet::remark);
  }

  private boolean refuses() {
    return HeadlessFx.call(
        () -> at.button(messages.text("upkeep.rename-keyword.yes")).isDisabled());
  }

  private void agree() {
    at.press(at.button(messages.text("upkeep.rename-keyword.yes")));
  }

  private void await(String a, String b) {
    HeadlessFx.waitUntil("a.org", () -> read("a.org").equals(a));
    HeadlessFx.waitUntil("b.org", () -> read("b.org").equals(b));
    HeadlessFx.waitUntil("idle", () -> !command().disabled().get());
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(OLD, read("old.org_archive"));
  }

  private String preferences() {
    return files.read(files.preferencesFile());
  }

  @Test
  void withoutThePreferencesOnlyTheFilesThatDeclareItChange() {
    open(TODO);
    String before = preferences();
    UpkeepSheet sheet = ask("WAIT", "HOLD");
    assertEquals(
        String.join(
            "\n",
            "One entry will change, in one file.",
            messages.count("upkeep.keyword.lines", 1),
            messages.count("upkeep.keyword.kept", 2),
            messages.text("upkeep.keyword.log")),
        remark(sheet));
    agree();
    await(A.replace("* WAIT", "* HOLD").replace("WAIT(", "HOLD("), B);
    assertEquals(before, preferences());
    at.run(CommandId.UNDO);
    await(A, B);
    assertTrue(HeadlessFx.call(() -> at.window.commands().get(CommandId.UNDO).disabled().get()));
  }

  @Test
  void withThePreferencesEveryFileChangesAndIsOneStep() {
    open(TODO);
    UpkeepSheet sheet = ask("WAIT", "HOLD");
    HeadlessFx.run(() -> sheet.option().setSelected(true));
    assertEquals(
        String.join(
            "\n",
            "2 entries will change, in 2 files.",
            messages.count("upkeep.keyword.lines", 1),
            messages.count("upkeep.keyword.lost", 1),
            messages.text("upkeep.keyword.log"),
            messages.text("upkeep.keyword.undo")),
        remark(sheet));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("rename-keyword", at.scene);
    agree();
    await(A.replace("* WAIT", "* HOLD").replace("WAIT(", "HOLD("), B.replace("WAIT", "HOLD"));
    TestWorkspace.await(
        at.session,
        state ->
            state
                .preferences()
                .todo()
                .sequences()
                .getFirst()
                .active()
                .equals(List.of("TODO", "HOLD")));
    var todo = at.session.stateProperty().get().preferences().todo();
    assertEquals("w", todo.keyword("HOLD").key().orElseThrow());
    HeadlessFx.waitUntil("state", () -> at.keyword("B1").equals("HOLD"));

    at.run(CommandId.UNDO);
    await(A, B);
    assertTrue(preferences().contains("HOLD"));
  }

  @Test
  void aWordThatCannotBeOneIsRefusedBeforeAnythingIsWritten() {
    open(TODO);
    UpkeepSheet sheet = ask("WAIT", "HOLD");
    assertFalse(refuses());
    for (String wrong : List.of("a b", "A(a)", "A|", "COMMENT")) {
      HeadlessFx.run(() -> sheet.name().setText(wrong));
      assertEquals(messages.text("operation.invalid-keyword"), remark(sheet));
      assertTrue(refuses());
    }
    HeadlessFx.run(() -> sheet.name().setText("DONE"));
    assertEquals(messages.text("operation.keyword-exists"), remark(sheet));
    assertTrue(refuses());
    // The title of an entry of the other file begins with it.
    HeadlessFx.run(() -> sheet.name().setText("Later"));
    assertFalse(refuses());
    HeadlessFx.run(() -> sheet.option().setSelected(true));
    assertEquals(messages.count("upkeep.keyword.titles", 1), remark(sheet));
    assertTrue(refuses());
    assertEquals(List.of(A, B), List.of(read("a.org"), read("b.org")));
  }

  @Test
  void aDryRunWritesNeitherFilesNorPreferences() {
    open(TODO + "[safety]\ndry_run = true\n");
    String before = preferences();
    UpkeepSheet sheet = ask("WAIT", "HOLD");
    HeadlessFx.run(() -> sheet.option().setSelected(true));
    assertTrue(remark(sheet).endsWith(messages.text("write.blocked.dry-run")));
    agree();
    HeadlessFx.waitUntil(
        "pages",
        () ->
            at.sheet().filter(ChangeSheet.class::isInstance).stream()
                .anyMatch(shown -> ((ChangeSheet) shown).pages().size() == 2));
    assertEquals(List.of(A, B, before), List.of(read("a.org"), read("b.org"), preferences()));
  }
}
