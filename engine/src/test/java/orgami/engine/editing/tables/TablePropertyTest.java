package orgami.engine.editing.tables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.engine.editing.tables.TableResult.Edits;
import orgami.orgcore.edit.TextEdit;

/** What holds for any text and any caret. The messages name the seed, never the text. */
class TablePropertyTest {
  /** The first ones are plain, so that most commands apply. */
  private static final String[] PIECES = {
    "|",
    "|",
    "|",
    "|",
    "|",
    "| ",
    " | ",
    " |",
    "||",
    "a",
    "bc",
    "12",
    "-3",
    " ",
    "  ",
    "\t",
    "x y",
    "\u4e2d",
    "e\u0301",
    "\u0301",
    "\uD83D\uDE00",
    "\uD83D",
    "\u200B",
    "[[a][b]]",
    "[[a",
    "][b]]",
    "=[[c]]=",
    "<r>",
    "<c5>",
    "#",
    "$",
    "=$1",
    "+",
    "-",
    "\r",
    "\u0001",
    "\uFE0F",
    "\u05D0\u05B8"
  };

  private static final int PLAIN_PIECES = 18;

  private static final String[] STARTS = {
    "|",
    "|",
    "|",
    "|",
    "| ",
    " |",
    "\t| ",
    "|-",
    "|-+-",
    "|--+--|",
    "| # |",
    "",
    "- ",
    "* ",
    "text",
    "#+TBLFM: $1=2",
    "#+begin_src x",
    "#+end_src",
    "+---+",
    ":NOTES:",
    ":END:",
    "\uFEFF"
  };
  private static final int PLAIN_STARTS = 11;

  /** Blanks, the byte order mark, and what tables are drawn with. */
  private static final String DRAWN = " \t\r\n|+-\uFEFF";

  private static final Set<TableCommand> DELETING =
      Set.of(TableCommand.DELETE_ROW, TableCommand.DELETE_COLUMN);

  /** They may add a row, which takes over the mark of the row of the caret. */
  private static final Set<TableCommand> ADDING =
      Set.of(
          TableCommand.NEXT_CELL,
          TableCommand.NEXT_ROW,
          TableCommand.INSERT_ROW,
          TableCommand.INSERT_RULE_AND_MOVE);

  private static String text(Random random) {
    StringBuilder text = new StringBuilder();
    boolean plain = random.nextInt(3) > 0;
    String ending = random.nextInt(4) == 0 ? "\r\n" : "\n";
    for (int line = random.nextInt(8); line >= 0; line--) {
      text.append(STARTS[random.nextInt(plain ? PLAIN_STARTS : STARTS.length)]);
      for (int i = random.nextInt(10); i > 0; i--) {
        text.append(PIECES[random.nextInt(plain ? PLAIN_PIECES : PIECES.length)]);
      }
      if (line > 0 || random.nextInt(4) > 0) {
        text.append(random.nextInt(30) == 0 ? "\r\n" : ending);
      }
    }
    return text.toString();
  }

  @Test
  void onlyTheTableOfTheCaretChanges() {
    Map<TableCommand, Integer> edited = new EnumMap<>(TableCommand.class);
    for (int seed = 0; seed < 60_000; seed++) {
      Random random = new Random(seed);
      String text = text(random);
      TableCommand command = TableCommand.values()[random.nextInt(TableCommand.values().length)];
      if (check(new Buffer(text, random.nextInt(text.length() + 1)), command, "seed " + seed)) {
        edited.merge(command, 1, Integer::sum);
      }
    }
    for (TableCommand command : TableCommand.values()) {
      assertTrue(edited.getOrDefault(command, 0) > 100, command + ": " + edited);
    }
  }

  @Test
  void fixturesAtManyCarets() throws IOException {
    Path fixtures =
        Path.of(System.getProperty("orgami.oracle.directory")).resolveSibling("fixtures");
    List<Path> files;
    try (var found = Files.walk(fixtures)) {
      files = found.filter(file -> file.toString().endsWith(".org")).sorted().toList();
    }
    assertTrue(files.size() > 10);
    int edited = 0;
    for (Path file : files) {
      String text = Files.readString(file);
      Random random = new Random(1);
      for (int i = 0; i < 40; i++) {
        int caret = random.nextInt(text.length() + 1);
        // Half of them in a line that may be of a table.
        int row = i % 2 == 0 ? -1 : text.indexOf("\n|", caret);
        int place = row < 0 ? caret : Math.min(text.length(), row + 2 + random.nextInt(9));
        for (TableCommand command : TableCommand.values()) {
          String where = file.getFileName() + " at " + place;
          edited += check(new Buffer(text, place), command, where) ? 1 : 0;
        }
      }
    }
    assertTrue(edited > 0, "edited " + edited);
  }

  /** Returns whether the command applied. */
  private static boolean check(Buffer before, TableCommand command, String where) {
    if (!(before.run(command) instanceof Edits edits)) {
      return false;
    }
    String text = before.text();
    int start = lineStart(text, before.caret());
    int end = lineEnd(text, before.caret());
    while (start > 0 && isRow(text, lineStart(text, start - 1))) {
      start = lineStart(text, start - 1);
    }
    while (end < text.length() && isRow(text, end)) {
      end = lineEnd(text, end);
    }
    for (TextEdit edit : edits.edits()) {
      assertTrue(edit.start() >= start && edit.end() <= end, where);
    }
    Buffer after = before.after(edits);
    assertTrue(after.caret() <= after.text().length(), where);
    int moved = after.text().length() - text.length();
    if (!DELETING.contains(command)) {
      String ignored = DRAWN + (ADDING.contains(command) ? "#$*" : "");
      assertTrue(after.caret() >= start && after.caret() <= end + moved, where);
      assertEquals(
          contents(text.substring(start, end), ignored),
          contents(after.text().substring(start, end + moved), ignored),
          where);
    }
    if (command == TableCommand.ALIGN && !contents(text.substring(start, end), DRAWN).isEmpty()) {
      // A second time only the caret may move; a bar alone becomes a cell at the second time.
      assertEquals(new Edits(List.of(), edits.caret()), after.run(command), where);
    }
    return true;
  }

  private static int lineStart(String text, int offset) {
    return text.lastIndexOf('\n', offset - 1) + 1;
  }

  private static int lineEnd(String text, int offset) {
    int newline = text.indexOf('\n', offset);
    return newline < 0 ? text.length() : newline + 1;
  }

  private static boolean isRow(String text, int start) {
    return text.substring(start, lineEnd(text, start)).matches("(?s)\uFEFF?[ \t]*\\|.*");
  }

  /** What the cells hold, in any order. */
  private static String contents(String table, String ignored) {
    return table
        .codePoints()
        .filter(c -> ignored.indexOf(c) < 0)
        .sorted()
        .mapToObj(Character::toString)
        .collect(Collectors.joining());
  }
}
