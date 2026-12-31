package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleWords;
import orgami.app.testing.TestWorkspace;
import orgami.store.Guarantee;

/** The diagnostics on the clipboard, which is that of the headless platform. */
@ExtendWith(HeadlessFx.class)
class DiagnosticActionsTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private EventfulSession eventful;
  private MainWindow window;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    eventful = new EventfulSession(files);
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> {
      Clipboard.getSystemClipboard().setContent(new ClipboardContent());
      if (window != null) {
        window.stage().close();
      }
    });
    files.close();
    eventful.close();
  }

  private void show(Session session, Messages messages) {
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> true,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      window.stage().show();
    });
  }

  private String copied(String said) {
    HeadlessFx.run(() -> window.commands().get(CommandId.COPY_DIAGNOSTICS).run());
    Scene scene = window.stage().getScene();
    HeadlessFx.waitUntil(
        "copied", () -> ((Label) scene.lookup(".diagnostics-status")).getText().equals(said));
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
  }

  private static void assertHas(String text, String... lines) {
    List<String> all = text.lines().toList();
    for (String line : lines) {
      assertTrue(all.contains(line), () -> "no line " + line + " in\n" + text);
    }
  }

  private static void assertSays(String text, String section, String... facts) {
    String line =
        text.lines().filter(one -> one.startsWith(section + ": ")).findFirst().orElseThrow();
    assertTrue(List.of(line.split(" ")).containsAll(List.of(facts)), line);
  }

  @Test
  void theTextOfAMarkedWorkspaceHasItsCountsAndNoMark() {
    eventful.withMarkedWorkspace().run("zqx first", "ZQXDONE");
    show(eventful.session(), Messages.load(Language.ENGLISH));
    String text = copied("Diagnostics copied to the clipboard");

    assertFalse(text.toLowerCase(Locale.ROOT).contains(EventfulSession.MARKER), text);
    assertFalse(text.contains(directory.toString()), text);
    SessionState state = HeadlessFx.call(() -> eventful.session().stateProperty().get());
    assertHas(
        text,
        "language: english",
        "files: 2",
        // The three of the first file, the one that the conflict has added, and the other file.
        "entries: 5",
        "folders: 1",
        "files.unreadable: 0",
        "files.read-only: 0",
        "files.in-conflict: 0",
        "todo: changed sequences=1 keywords=2 repeat_to_state=SET",
        "log: changed done=NONE into_drawer=DEFAULT reschedule=NONE redeadline=NONE repeat=TIME"
            + " states_order_reversed=true clock_into_drawer=SET refile=NONE clock_out_note=false"
            + " done_with_time=true keep_closed=false",
        "property: changed properties=1",
        "view: changed views=1",
        "search: changed group_by=SET kind=ALL preview=true case=IGNORE" + " ignore_accents=false",
        "capture: changed position=FIRST_CHILD asked_position=FIRST_CHILD default_template=SET"
            + " default_keyword=SET default_tags=1 suggest=RECENT recent_count=6 after=NOTICE"
            + " keep_draft=true show_preview=true templates=1",
        "git: changed enabled=true repository=SET executable=DEFAULT environment=SHELL commit=MANUAL"
            + " commit_idle_minutes=5 sync=MANUAL fetch_minutes=15 quit_seconds=8 pull=true push=true"
            + " commit_message=SET",
        "history: default backups=true compare=PREVIOUS entry_versions=500 search_results=200",
        "ical: changed enabled=true output=SET include=DEFAULT include_holidays=false dates=4"
            + " scheduled_prefix=SET deadline_prefix=SET categories=1 horizon_days=366"
            + " alarm_minutes=0 description=false",
        "menu_bar: changed show=6 items=15 title_length=60 view=SET",
        "reminder: changed reminders=1",
        "emacs: default lock_files=WARN",
        "attach: default directory=DEFAULT open_extensions=0",
        "editor: default keymap=MACOS inline_images=FILE wrap=true save_on_focus_loss=true"
            + " image_width=0 fold_drawers=true fold_blocks=false continue_lists=true"
            + " tab_indents_lists=true return_follows_link=false click_follows_link=false"
            + " click_checks_boxes=true paste_address_as_link=true tab_writes=TAB caret_blink=true"
            + " caret=BAR highlight_code=true fade_done_headlines=true level_colors=true"
            + " search_case=SMART kills_to_clipboard=true text_width=0"
            + " highlight_current_line=false line_numbers=OFF auto_pair=false"
            + " hide_leading_stars=false enter_on_empty_item=NEWLINE autosave_seconds=0");
    // Of these sections, what the user has written.
    assertSays(text, "lists", "default_sort=1");
    assertSays(text, "calendar", "plan_query=SET", "hidden_calendars=1");
    assertSays(text, "ui", "fonts_interface=SET", "fonts_monospace=SET", "fonts_editor=SET");
    assertSays(
        text,
        "ui",
        "fonts_editor_scale_percent=115",
        "fonts_editor_line_spacing_percent=50",
        "fonts_page_line_spacing_percent=25");
    assertSays(text, "dates", "past_days_counted=9");
    assertSays(text, "clock", "rounding_minutes=5", "in_state=SET", "out_state=SET");
    assertSays(text, "refile", "recent_count=4");
    long findings =
        text.lines()
            .filter(line -> line.startsWith("findings."))
            .mapToLong(line -> Long.parseLong(line.substring(line.indexOf(": ") + 2)))
            .sum();
    assertTrue(findings > 0, text);
    assertEquals(
        Guarantee.missing(List.of(directory)).size(),
        text.lines().filter(line -> line.startsWith("not-guaranteed.")).count());
    assertEquals(state.content().diagnostics().size(), findings);

    String refusals = text.substring(text.indexOf("[refusals"), text.indexOf("[synchronisations]"));
    for (String expected :
        List.of(
            " set-title: EntryNotResolved NOT_FOUND",
            " set-title: ByPolicy test.held",
            // Backups that were not restored.
            " restore-backup: restore.changed-since",
            " restore-backup: ByPolicy test.held",
            // A save of the note editor.
            " edit-body: ByPolicy test.held",
            " set-title: CHANGED_ON_DISK",
            " ?: java.lang.IllegalStateException")) {
      assertTrue(refusals.contains(expected), text);
    }
    assertEquals(7, refusals.lines().filter(line -> line.startsWith("20")).count(), text);
    assertTrue(text.contains(": FAILED at status: GIT_NOT_FOUND"), text);
    assertTrue(
        text.substring(text.indexOf("[log]")).contains("refused, file untouched: ByPolicy"), text);
  }

  @Test
  void theTextOfTheSecondSampleHasNoneOfItsNames() {
    eventful.withSecondSample().run("Hedge trimmer cuts out", "MENDED");
    show(eventful.session(), Messages.load(Language.ENGLISH));
    String text = copied("Diagnostics copied to the clipboard");

    SessionState state = HeadlessFx.call(() -> eventful.session().stateProperty().get());
    assertEquals(Set.of(), SampleWords.in(text, SampleWords.of(state)));
    assertFalse(text.contains(directory.toString()), text);
    assertHas(
        text,
        "files: " + state.content().files().size(),
        "entries: " + state.content().entryCount(),
        "files.read-only.Archive: 1");
  }

  @Test
  void anExceptionThatNobodyCatchesIsThereWithoutItsMessage() throws Exception {
    show(files.session(Optional.empty()), Messages.load(Language.ENGLISH));
    ByteArrayOutputStream console = new ByteArrayOutputStream();
    AtomicReference<Thread.UncaughtExceptionHandler> before = new AtomicReference<>();
    Thread.UncaughtExceptionHandler others = Thread.getDefaultUncaughtExceptionHandler();
    HeadlessFx.run(() -> {
      before.set(Thread.currentThread().getUncaughtExceptionHandler());
      // On the thread on which the application does it.
      UncaughtExceptions.install(new PrintStream(console, true, StandardCharsets.UTF_8));
    });
    try {
      Thread other =
          Thread.ofPlatform()
              .name("other")
              .start(() -> {
                throw new IllegalStateException("zqx one", new IOException("zqx cause"));
              });
      other.join();
      Platform.runLater(() -> {
        throw new IllegalArgumentException("zqx two");
      });
      HeadlessFx.waitUntil(
          "thrown", () -> console.toString(StandardCharsets.UTF_8).contains("two"));
    } finally {
      Thread.setDefaultUncaughtExceptionHandler(others);
      HeadlessFx.run(() -> Thread.currentThread().setUncaughtExceptionHandler(before.get()));
    }

    String text = copied("Diagnostics copied to the clipboard");
    for (String has : List.of(text, eventful.logged())) {
      assertTrue(
          has.contains("An exception was not caught: java.lang.IllegalStateException at "), has);
      assertTrue(has.contains(" < java.io.IOException at "), has);
      assertTrue(
          has.contains("An exception was not caught: java.lang.IllegalArgumentException at "), has);
      assertFalse(has.contains(EventfulSession.MARKER), has);
    }
    String printed = console.toString(StandardCharsets.UTF_8);
    assertTrue(
        printed.startsWith(
            "Exception in thread \"other\" java.lang.IllegalStateException: zqx one"),
        printed);
    assertTrue(printed.contains("Caused by: java.io.IOException: zqx cause"), printed);
    assertTrue(printed.contains("java.lang.IllegalArgumentException: zqx two"), printed);
  }

  @Test
  void theCommandIsInTheHelpMenuAndSpeaksFrench() {
    Session session = files.session(Optional.empty());
    show(session, Messages.load(Language.FRENCH));
    HeadlessFx.run(() -> {
      Menu help = ((MenuBar) window.stage().getScene().lookup(".menu-bar")).getMenus().getLast();
      assertEquals("Aide", help.getText());
      assertEquals(
          List.of("Copier le diagnostic", "À propos d’orgami"),
          help.getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList());
      assertEquals(Optional.empty(), window.commands().get(CommandId.COPY_DIAGNOSTICS).shortcut());
    });
    String text = copied("Diagnostic copié dans le presse-papiers");
    assertHas(
        text,
        "language: french",
        "todo: default sequences=1 keywords=2 repeat_to_state=DEFAULT",
        "files: 0");
  }

  /** The first of them are in the file that has just got another name. */
  @Test
  void theLogIsThatOfTheLastTwoHundredLines() throws IOException {
    show(files.session(Optional.empty()), Messages.load(Language.ENGLISH));
    String start = "2026-12-02T09:00:00.000Z INFO orgami.x.Y: line ";
    String first =
        IntStream.range(100, 250).mapToObj(i -> start + i + "\n").collect(Collectors.joining());
    Path logs = Files.createDirectories(files.data().resolve("logs"));
    // As full as it can be, so that the next line starts another file.
    Files.writeString(
        logs.resolve("orgami.log"), "x".repeat(1_000_000 - first.length() - 1) + "\n" + first);
    IntStream.range(250, 350)
        .forEach(i -> eventful.log().accept(Level.INFO, "orgami.x.Y", "line " + i));

    String text = copied("Diagnostics copied to the clipboard");
    assertTrue(Files.exists(logs.resolve("orgami.1.log")));
    assertEquals(
        IntStream.range(150, 350).mapToObj(i -> "line " + i).toList(),
        text.substring(text.indexOf("[log]\n") + 6)
            .lines()
            .map(line -> line.substring(line.indexOf(": ") + 2))
            .toList());
  }

  /** Only the last ones are kept, however many there are. */
  @Test
  void theRefusalsAreFiftyAtMost() {
    Session session = files.session(Optional.empty());
    for (int i = 0; i < 60; i++) {
      session.writer().submitPair(directory.resolve("a.org"), _ -> null, _ -> {});
    }
    HeadlessFx.waitUntil("refused", () -> session.writer().incidents().size() == 50);
    assertEquals("NOT_TRIED CLOSED", session.writer().incidents().getLast().code().toString());
  }
}
