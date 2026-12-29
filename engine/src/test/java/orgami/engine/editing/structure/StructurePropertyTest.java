package orgami.engine.editing.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.editing.structure.EditResult.Edits;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.settings.Settings;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.Entry;

/** Properties of every command, on texts made at random and on the files of {@code fixtures}. */
final class StructurePropertyTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final int TEXTS = 10000;

  /** What a command may touch. */
  private enum Touches {
    /** The line of the caret. */
    LINE,
    /** The lines of the selection, or that of the caret. */
    SELECTED_LINES,
    /** Nothing: it only adds text. */
    NONE,
    /** Lines change place, and none changes. */
    ORDER,
    /** The entry of the caret without its children, and the headlines of its parents. */
    ENTRY,
    /** The headlines and the text of the entries of the caret and of the selection. */
    ENTRIES
  }

  private enum Command {
    TOGGLE(Touches.SELECTED_LINES),
    CYCLE(Touches.ENTRY),
    STAMP(Touches.LINE),
    PROMOTE(Touches.ENTRIES),
    DEMOTE(Touches.ENTRIES),
    PROMOTE_SUBTREE(Touches.ENTRIES),
    DEMOTE_SUBTREE(Touches.ENTRIES),
    UP(Touches.ORDER),
    DOWN(Touches.ORDER),
    DRAWER(Touches.NONE),
    PROPERTIES(Touches.NONE);

    private final Touches touches;

    Command(Touches touches) {
      this.touches = touches;
    }

    EditResult run(EditorText text, Selection at) {
      return switch (this) {
        case TOGGLE -> StructureCommands.toggleHeading(text, at);
        case CYCLE -> cycle(text, at);
        case STAMP ->
            StructureCommands.timestamp(text, at, true, When.day(new OrgDate(2024, 3, 5)));
        case PROMOTE -> StructureCommands.promote(text, at);
        case DEMOTE -> StructureCommands.demote(text, at);
        case PROMOTE_SUBTREE -> StructureCommands.promoteSubtree(text, at);
        case DEMOTE_SUBTREE -> StructureCommands.demoteSubtree(text, at);
        case UP -> StructureCommands.moveUp(text, at);
        case DOWN -> StructureCommands.moveDown(text, at);
        case DRAWER -> StructureCommands.insertDrawer(text, at, "NOTES");
        case PROPERTIES -> StructureCommands.insertPropertyDrawer(text, at);
      };
    }
  }

  private static EditResult cycle(EditorText text, Selection at) {
    for (NoteInput note : List.of(new NoteInput.Unasked(), new NoteInput.Text("a"))) {
      KeywordResult result =
          StructureCommands.cycleKeyword(text, at, false, NOW, note, Repetition.CONTINUE_FAR);
      if (result instanceof KeywordResult.Answered(EditResult answer)) {
        return answer;
      }
    }
    throw new AssertionError("a note was given, and is asked for again");
  }

  private static final List<String> LINES =
      List.of(
          "* Garden",
          "** TODO Water :home:",
          "** DONE Mow   :a:b:",
          "*** Can [0/1]",
          "** TODO",
          "* NEXT [#A] COMMENT Dig",
          "SCHEDULED: <2024-02-01 Thu +1w>",
          "CLOSED: [2024-02-01 Thu 10:00] DEADLINE: <2024-03-01 Fri>",
          ":PROPERTIES:",
          ":A: 1",
          ":LOGGING: DONE(@)",
          ":END:",
          ":LOGBOOK:",
          ":NOTES:",
          "Text",
          "  Indented text <2024-02-01 Thu>--<2024-02-03 Sat>",
          "\tTab",
          "- item",
          "  - [ ] nested",
          "- [X] term :: a <2024-02-01 Thu>",
          "1. one",
          "",
          "",
          "   ",
          "# comment",
          "#+caption: a",
          "#+TODO: TODO NEXT(!) | DONE(@) GONE",
          "#+STARTUP: odd logdone",
          "#+begin_src sh",
          "#+end_src",
          "#+begin_quote",
          "#+end_quote",
          "| a | b |",
          "|---+---|",
          ": fixed",
          "-----",
          "[fn:1] note",
          "CLOCK: [2024-02-01 Thu 10:00]--[2024-02-01 Thu 11:00] =>  1:00",
          "\\begin{a}",
          "%%(a) b",
          "\uD83D\uDE00 e\u0301",
          "a\rb");

  private final Map<Command, Integer> changes = new EnumMap<>(Command.class);

  @Test
  void onRandomTexts() {
    Preferences adapted =
        new PreferencesReader().read("format.adapt_indentation = true").preferences();
    SplittableRandom random = new SplittableRandom(20240229);
    for (int i = 0; i < TEXTS; i++) {
      String text = text(random);
      Preferences preferences = i % 3 == 0 ? adapted : Preferences.DEFAULTS;
      Settings settings = MarkedText.settings(text, preferences);
      for (Command command : Command.values()) {
        int caret = random.nextInt(text.length() + 1);
        int anchor = random.nextInt(3) == 0 ? random.nextInt(text.length() + 1) : caret;
        EditorText editor = EditorText.file(text, settings, preferences);
        check(command, editor, new Selection(anchor, caret), "text " + i);
        checkSubtree(command, editor, new Selection(anchor, caret), "text " + i);
      }
    }
    for (Command command : Command.values()) {
      assertTrue(changes.getOrDefault(command, 0) > TEXTS / 50, () -> "seldom used: " + command);
    }
  }

  @Test
  void onTheFixtures() throws IOException {
    try (Stream<Path> found = Files.walk(fixtures())) {
      for (Path file : found.filter(path -> path.toString().endsWith(".org")).toList()) {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Settings settings = MarkedText.settings(text, Preferences.DEFAULTS);
        EditorText editor = EditorText.file(text, settings, Preferences.DEFAULTS);
        int step = Math.max(1, text.length() / 150);
        for (int caret = 0; caret <= text.length(); caret += step) {
          for (Command command : Command.values()) {
            String where = file.getFileName() + " at " + caret;
            check(command, editor, Selection.at(caret), where);
            int anchor = Math.min(text.length(), caret + 2 * step);
            check(command, editor, new Selection(anchor, caret), where);
          }
        }
      }
    }
  }

  private static Path fixtures() {
    Path directory = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(directory.resolve("fixtures"))) {
      directory = directory.getParent();
    }
    return directory.resolve("fixtures");
  }

  private static String text(SplittableRandom random) {
    StringBuilder text = new StringBuilder(random.nextInt(20) == 0 ? "\uFEFF" : "");
    int endings = random.nextInt(4);
    int count = random.nextInt(14);
    for (int i = 0; i < count; i++) {
      text.append(LINES.get(random.nextInt(LINES.size())));
      boolean last = i == count - 1 && random.nextInt(3) == 0;
      boolean carriage = endings == 1 || endings == 2 && random.nextBoolean();
      text.append(last ? "" : carriage ? "\r\n" : "\n");
    }
    return text.toString();
  }

  private void check(Command command, EditorText editor, Selection at, String where) {
    EditResult result = command.run(editor, at);
    if (!(result instanceof Edits edits)) {
      return;
    }
    changes.merge(command, 1, Integer::sum);
    String what = command + " in " + where;
    String text = editor.text();
    int covered = 0;
    for (TextEdit edit : edits.edits()) {
      assertTrue(covered <= edit.start() && edit.end() <= text.length(), what);
      assertTrue(!text.substring(edit.start(), edit.end()).equals(edit.replacement()), what);
      covered = edit.end();
    }
    String after = edits.apply(text);
    assertTrue(edits.selection().end() <= after.length(), what);
    if (!text.contains("\r\n") && !text.contains("\r")) {
      assertTrue(!after.contains("\r"), what);
    }
    if (text.contains("\r\n") && !text.replace("\r\n", "").contains("\n")) {
      assertTrue(!after.replace("\r\n", "").contains("\n"), what);
    }
    if (command.touches == Touches.ORDER) {
      // A blank line that becomes the last one ends the line above it, as in Emacs.
      boolean finished = text.endsWith("\n");
      assertEquals(sortedLines(text, finished), sortedLines(after, finished), what);
    } else {
      List<int[]> allowed = allowed(command.touches, editor, at);
      for (TextEdit edit : edits.edits()) {
        boolean inside =
            edit.start() == edit.end() && command.touches == Touches.NONE
                || allowed.stream()
                    .anyMatch(span -> span[0] <= edit.start() && edit.end() <= span[1]);
        assertTrue(inside, what);
      }
    }
  }

  private static List<String> sortedLines(String text, boolean blankOnes) {
    String whole = text.endsWith("\n") ? text : text + "\n";
    return whole
        .replace("\uFEFF", "")
        .replace("\r\n", "\n")
        .lines()
        .filter(line -> blankOnes || !line.isEmpty())
        .sorted()
        .toList();
  }

  private static List<int[]> allowed(Touches touches, EditorText editor, Selection at) {
    String text = editor.text();
    return switch (touches) {
      case LINE -> List.of(lines(text, at.caret(), at.caret()));
      case SELECTED_LINES -> List.of(lines(text, at.start(), at.end()));
      case NONE, ORDER -> List.of();
      case ENTRY, ENTRIES -> {
        List<int[]> spans = new ArrayList<>();
        List<Entry> entries =
            OrgParser.parse(SourceText.of(text), editor.settings().syntax()).allEntries();
        for (Entry entry : entries) {
          int start = entry.span().start();
          int end = entry.span().end();
          boolean touched = (start <= at.end() || start == 1) && at.start() <= end;
          if (touched && touches == Touches.ENTRIES) {
            spans.add(new int[] {start, end});
          } else if (touched) {
            spans.add(new int[] {start, entry.headline().span().end()});
            boolean own =
                entry.ownSpan().start() <= at.caret() && at.caret() <= entry.ownSpan().end();
            if (own) {
              spans.add(new int[] {start, entry.ownSpan().end()});
            }
          }
        }
        yield spans;
      }
    };
  }

  private static int[] lines(String text, int from, int to) {
    int end = text.indexOf('\n', to);
    return new int[] {text.lastIndexOf('\n', from - 1) + 1, end < 0 ? text.length() : end + 1};
  }

  /** The first entry that has the caret, as the text of an editor. */
  private static void checkSubtree(Command command, EditorText file, Selection at, String where) {
    String text = file.text();
    for (Entry entry :
        OrgParser.parse(SourceText.of(text), file.settings().syntax()).allEntries()) {
      int start = entry.span().start();
      int end = entry.span().end();
      if (start <= at.start() && at.end() <= end) {
        EditorText editor =
            new EditorText(
                text.substring(0, start),
                text.substring(start, end),
                text.substring(end),
                Extent.SUBTREE,
                file.settings(),
                file.preferences());
        Selection own = new Selection(at.anchor() - start, at.caret() - start);
        if (command.run(editor, own) instanceof Edits edits) {
          String after = edits.apply(editor.text());
          List<Entry> now =
              OrgParser.parse(SourceText.of(after), file.settings().syntax()).allEntries();
          String what = command + " in an entry of " + where;
          assertEquals(0, now.getFirst().span().start(), what);
          assertEquals(entry.level(), now.getFirst().level(), what);
          assertTrue(now.stream().skip(1).allMatch(one -> one.level() > entry.level()), what);
        }
        return;
      }
    }
  }
}
