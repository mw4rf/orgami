package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.engine.editing.lists.ListEditing.COMMANDS;
import static orgami.engine.editing.lists.ListEditing.after;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.preferences.Preferences;

/**
 * The commands on texts that nobody wrote: they never throw, their edits are in order, no word is
 * lost or doubled, and outside the list and the line of the caret only the cookies and the
 * alignment of the headline change.
 */
class ListCommandsRandomTest {
  private static final int TEXTS = 1500;
  private static final int CARETS_OF_A_FIXTURE = 25;

  private static final Pattern WORD = Pattern.compile("w[0-9]+");
  private static final Pattern COOKIE = Pattern.compile("\\[[0-9]*(?:%|/[0-9]*)\\]");

  private static final List<Preferences> PREFERENCES =
      List.of(
          Preferences.DEFAULTS,
          orgami.engine.Files.preferences("format.list_indent_offset = 2"),
          orgami.engine.Files.preferences("format.blank_before_new_entry = \"always\""));

  private static final List<String> STARTS =
      List.of(
          "- ",
          "+ ",
          " * ",
          "1. ",
          "2) ",
          "9. ",
          "10.  ",
          "- [ ] ",
          "- [X] ",
          "1. [@5] ",
          "-",
          "",
          "- [-] ",
          "- [x] ",
          "* ",
          "** TODO ",
          ":D:",
          ":END:",
          "#+begin_quote",
          "#+end_quote",
          "#+begin_src sh",
          "#+end_src",
          "| ",
          "#+attr_org: :radio t",
          "\\begin{a}",
          "- a :: ");

  private static final List<String> ENDS =
      List.of("", "", "", " ", " [/]", " [0%]", " ::", " :: x", " :tag:", " [[file:a][b]]", " é日");

  @Test
  void neverThrowsAndKeepsEveryWord() {
    Random random = new Random(20240229);
    int changed = 0;
    for (int i = 0; i < TEXTS; i++) {
      String text = text(random);
      int caret = notInWord(text, random.nextInt(text.length() + 1));
      Preferences preferences = PREFERENCES.get(random.nextInt(PREFERENCES.size()));
      ListInput input = ListEditing.input(text, caret, preferences);
      for (var command : COMMANDS.entrySet()) {
        String place = command.getKey() + " on text " + i;
        ListResult result;
        try {
          result = command.getValue().apply(input);
        } catch (RuntimeException e) {
          throw new AssertionError(place, e);
        }
        String after = after(input, result);
        assertEquals(words(text), words(after), place);
        assertOnlyTheEntryChanges(input, result, place);
        changed += result instanceof ListResult.Edits ? 1 : 0;
      }
    }
    assertTrue(changed > TEXTS, "changes: " + changed);
  }

  /** Returns the start of the word that a place is in: a new item would split it. */
  private static int notInWord(String text, int offset) {
    return WORD.matcher(text)
        .results()
        .filter(word -> word.start() < offset && offset < word.end())
        .map(word -> word.start())
        .findFirst()
        .orElse(offset);
  }

  private static String text(Random random) {
    StringBuilder text = new StringBuilder(random.nextInt(3) == 0 ? "* Head [/]\n" : "");
    int style = random.nextInt(4);
    int lines = 1 + random.nextInt(14);
    int column = 0;
    for (int i = 0; i < lines; i++) {
      column = Math.max(0, column + random.nextInt(9) - 4);
      if (random.nextInt(8) > 0) {
        text.append(random.nextInt(3) == 0 ? "\t".repeat(column / 8) : " ".repeat(column / 8 * 8))
            .append(" ".repeat(column % 8))
            .append(STARTS.get(random.nextInt(random.nextBoolean() ? 10 : STARTS.size())))
            .append(random.nextInt(8) == 0 ? "" : "w" + i)
            .append(ENDS.get(random.nextInt(ENDS.size())));
      }
      if (i < lines - 1 || random.nextBoolean()) {
        text.append(style == 0 || style == 1 && random.nextBoolean() ? "\r\n" : "\n");
      }
    }
    return text.toString();
  }

  private static List<String> words(String text) {
    return WORD.matcher(text).results().map(found -> found.group()).sorted().toList();
  }

  /** Returns the text of the other entries, which no command may touch. */
  private static void assertOnlyTheEntryChanges(ListInput input, ListResult result, String place) {
    if (!(result instanceof ListResult.Edits edits)) {
      return;
    }
    List<Integer> headlines = new ArrayList<>();
    Pattern.compile("^\\*+ ", Pattern.MULTILINE)
        .matcher(input.text())
        .results()
        .forEach(found -> headlines.add(found.start()));
    int start = headlines.stream().filter(at -> at <= input.caret()).reduce(0, (a, b) -> b);
    int end =
        headlines.stream()
            .filter(at -> at > input.caret())
            .findFirst()
            .orElse(input.text().length());
    assertTrue(edits.edits().getFirst().start() >= start, place);
    assertTrue(edits.edits().getLast().end() <= end, place);
  }

  /** The lines above the list and those under it are the same, but for the cookies. */
  @Test
  void onlyTheListChanges() {
    Random random = new Random(7);
    for (int i = 0; i < TEXTS; i++) {
      String above = "* Head [0/9]\nText [3/7] w1\n  \tindented\n\n";
      String under = "\n\nOther [%]\n1. a\n1. b\n\t text  \n* Next [0/3]\n- [ ] a\n";
      String list =
          "- w2\n"
              + text(random)
                  .replace("\r", "")
                  .replaceAll("(?m)^", "  ")
                  .replaceAll("\n\\s*\n", "\n");
      list = list.stripTrailing();
      ListInput input =
          ListEditing.input(
              above + list + under,
              above.length() + random.nextInt(list.length()),
              PREFERENCES.get(random.nextInt(PREFERENCES.size())));
      for (var command : COMMANDS.entrySet()) {
        String after = masked(after(input, command.getValue().apply(input)));
        String place = command.getKey() + " on text " + i;
        assertTrue(after.startsWith(masked(above)), place);
        assertTrue(after.endsWith(masked(under)), place);
      }
    }
  }

  private static String masked(String text) {
    return COOKIE.matcher(text).replaceAll("[/]");
  }

  static Stream<Path> fixtures() throws IOException {
    Path directory =
        Path.of(System.getProperty("orgami.oracle.directory")).resolveSibling("fixtures");
    try (Stream<Path> files = Files.walk(directory)) {
      return files.filter(file -> file.toString().endsWith(".org")).sorted().toList().stream();
    }
  }

  @ParameterizedTest
  @MethodSource("fixtures")
  void neverThrowsOnAFixture(Path file) throws IOException {
    String text = Files.readString(file);
    Random random = new Random(text.length());
    List<Integer> items = new ArrayList<>();
    Pattern.compile("^[ \\t]*(?:[-+]|[0-9]+[.)]) ", Pattern.MULTILINE)
        .matcher(text)
        .results()
        .forEach(found -> items.add(found.end()));
    for (int i = 0; i < CARETS_OF_A_FIXTURE; i++) {
      int caret =
          items.isEmpty() || i % 5 == 0
              ? random.nextInt(text.length() + 1)
              : items.get(random.nextInt(items.size()));
      ListInput input = ListEditing.input(text, caret, Preferences.DEFAULTS);
      COMMANDS.values().forEach(command -> after(input, command.apply(input)));
    }
  }
}
