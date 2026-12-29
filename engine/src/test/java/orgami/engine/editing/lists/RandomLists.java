package orgami.engine.editing.lists;

import java.util.List;
import java.util.Random;
import orgami.engine.Files;
import orgami.engine.preferences.Preferences;

/**
 * Texts with lists for {@link RecordedResultsTest}. A seed gives the same one for ever: the results
 * are recorded, so nothing may change here without recording them again.
 */
final class RandomLists {
  private static final List<Preferences> PREFERENCES =
      List.of(
          Preferences.DEFAULTS,
          Files.preferences("format.list_indent_offset = 2"),
          Files.preferences("format.blank_before_new_entry = \"always\""));

  private static final List<String> BULLETS = List.of("-", "+", "*", "1.", "1)", "7.", "10.", "a.");
  private static final List<String> AFTER_BULLET =
      List.of("", "", "", "", "[@5] ", "[@b] ", " ", "\t");
  private static final List<String> BOXES = List.of("[ ] ", "[X] ", "[-] ", "", "[ ] ");
  private static final List<String> TERMS = List.of("a :: ", "0:01:02 :: ", "a b :: ");
  private static final List<String> ENDS =
      List.of("", "", "", "", " ", " [/]", " [1/2]", " [50%]", " ::", " [[file:a][b]]", " \u00e9");
  private static final List<String> HEADLINES =
      List.of(
          "* Head [/]",
          "* Head",
          "* Head [2/3]   :tag:",
          "** Head [%] :a:b:",
          "* Head [/]\n:PROPERTIES:\n:ORDERED: t\n:END:",
          "* Head [/]\n:PROPERTIES:\n:COOKIE_DATA: recursive\n:END:",
          "* Head [/]\n:PROPERTIES:\n:COOKIE_DATA: todo\n:END:",
          "* Head [%]\nSome text [/]\n",
          "* Head [/]\n:LOGBOOK:\n- State\n:END:");
  private static final List<String> INSIDE =
      List.of(
          "words",
          "words [/]",
          "",
          "#+begin_quote\n%s- [ ] quoted\n%s#+end_quote",
          "#+begin_src sh\n%s- literal\n%s#+end_src",
          ":NOTE:\n%s- [X] in a drawer\n%s:END:",
          ":NOTE:",
          "#+begin_quote",
          "| a | b |");
  private static final List<String> ANYTHING =
      List.of(
          "",
          "words",
          ":D:",
          ":END:",
          "#+end_src",
          "* Next [/]",
          "\\begin{a}",
          "#+attr_org: :radio t");

  /** The first seed of the texts where most items have cookies. */
  static final int MANY_COOKIES = 4_000;

  private static final List<String> COOKIES =
      List.of("", " [/]", " [%]", " [1/2]", " [/] and [%]", " [0/0]");
  private static final List<String> INSIDE_WITH_COOKIES =
      List.of(
          "words [/]",
          "",
          "words",
          "#+begin_quote\n%s- [ ] quoted [/]\n%s  - [X] under\n%swords [%]\n%s#+end_quote",
          "#+begin_quote\n%swords [/]\n%s#+end_quote",
          ":NOTE:\n%s- [X] in a drawer [/]\n%s- [ ] another\n%s:END:");

  private final Random random;
  private final List<String> ends;
  private final List<String> inside;

  private RandomLists(int seed) {
    this.random = new Random(1_000_003L * seed);
    this.ends = seed < MANY_COOKIES ? ENDS : COOKIES;
    this.inside = seed < MANY_COOKIES ? INSIDE : INSIDE_WITH_COOKIES;
  }

  static ListInput input(int seed) {
    RandomLists lists = new RandomLists(seed);
    String text = lists.text(seed);
    int caret = lists.random.nextInt(text.length() + 1);
    if (lists.random.nextInt(3) > 0) {
      // Most commands want the first line of an item.
      List<Integer> items =
          java.util.regex.Pattern.compile("(?m)^[ \t]*(?:[-+]|[0-9]+[.)]) ")
              .matcher(text)
              .results()
              .map(item -> item.start() + lists.random.nextInt(item.end() - item.start() + 3))
              .toList();
      if (!items.isEmpty()) {
        caret = Math.min(text.length(), items.get(lists.random.nextInt(items.size())));
      }
    }
    return ListEditing.input(text, caret, PREFERENCES.get(seed % PREFERENCES.size()));
  }

  private <T> T one(List<T> values) {
    return values.get(random.nextInt(values.size()));
  }

  private String text(int seed) {
    StringBuilder text = new StringBuilder();
    if (seed % 41 == 0) {
      text.append('\uFEFF');
    }
    int parts = 1 + random.nextInt(3);
    for (int i = 0; i < parts; i++) {
      if (i > 0 || random.nextInt(3) > 0) {
        text.append(one(HEADLINES)).append('\n');
      }
      // One list in three has nothing unusual.
      addList(text, random.nextInt(3), random.nextInt(12) == 0 ? 60 : 1 + random.nextInt(12));
      if (random.nextInt(4) == 0) {
        text.append("\n\n");
        addList(text, 1, 1 + random.nextInt(4));
      }
    }
    if (random.nextInt(4) == 0) {
      text.setLength(text.length() - 1);
    }
    return switch (random.nextInt(8)) {
      case 0 -> text.toString().replace("\n", "\r\n");
      case 1 -> text.toString().replace("s\n", "s\r\n");
      default -> text.toString();
    };
  }

  private void addList(StringBuilder text, int disorder, int size) {
    int[] columns = new int[8];
    int level = 0;
    columns[0] = random.nextInt(4) == 0 ? random.nextInt(9) : 0;
    String bullet = one(BULLETS.subList(0, 6));
    boolean boxes = random.nextInt(3) > 0;
    boolean terms = random.nextInt(8) == 0;
    for (int i = 0; i < size; i++) {
      if (i > 0) {
        level = Math.clamp(level + random.nextInt(4) - 2, 0, Math.min(level + 1, 6));
        level = random.nextInt(4) == 0 ? Math.min(level + 1, 6) : level;
      }
      int column = columns[level] + (disorder == 2 ? random.nextInt(3) - 1 : 0);
      column = Math.max(0, column);
      String marker = disorder > 0 && random.nextInt(4) == 0 ? one(BULLETS) : bullet;
      if (column == 0 && marker.equals("*")) {
        marker = "-";
      }
      String indentation = indentation(column);
      columns[level + 1] = column + marker.length() + 1;
      text.append(indentation).append(marker).append(' ');
      if (disorder > 0) {
        text.append(one(AFTER_BULLET));
      }
      if (boxes && random.nextInt(6) > 0) {
        text.append(one(BOXES));
      }
      if (terms) {
        text.append(one(TERMS));
      }
      text.append("item ").append(i).append(one(ends)).append('\n');
      while (random.nextInt(5) == 0) {
        String inner = indentation(columns[random.nextInt(level + 2)]);
        text.append(inner).append(one(inside).replace("%s", inner)).append('\n');
      }
      if (disorder == 2 && random.nextInt(12) == 0) {
        text.append(one(ANYTHING)).append('\n');
      }
    }
  }

  private String indentation(int column) {
    return random.nextInt(6) == 0
        ? "\t".repeat(column / 8) + " ".repeat(column % 8)
        : " ".repeat(column);
  }
}
