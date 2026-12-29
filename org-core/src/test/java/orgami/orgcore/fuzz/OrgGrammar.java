package orgami.orgcore.fuzz;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Writes Org text from a grammar that has a rule for every kind of node and of inline object. The
 * rules are bent at random: closing lines are left out, headlines appear inside blocks and drawers,
 * line endings are mixed, and the words include characters that are easy to handle wrongly.
 *
 * <p>The same random generator gives the same text.
 */
final class OrgGrammar {
  private static final int MAX_DEPTH = 4;

  private static final List<String> WORDS =
      List.of(
          "alpha",
          "beta",
          "gamma",
          "x",
          "TODO",
          "DONE",
          "COMMENT",
          "WAITING",
          "SCHEDULED:",
          ":END:",
          ":tag:",
          "::",
          "|",
          "*",
          "\\",
          "]]",
          "[",
          "}}}",
          "--",
          "=>",
          "#+k:",
          "12:30",
          "\u00E9t\u00E9",
          "e\u0301",
          "\u05D0\u05D1",
          "\u0627\u0644",
          "\u202E",
          "\u00A0",
          "\u200B",
          "\uFEFF",
          "\uD83D\uDE00",
          "\uD83D",
          "\uDE00",
          "\0",
          "\r",
          "\f",
          "\u000B",
          "\u2028",
          "\u0085",
          "\uFF5C");

  private static final List<String> NAMES =
      List.of("LOGBOOK", "PROPERTIES", "properties", "a", "A-b_1", "\u00E9", "END", "$x");

  private static final List<String> BLOCK_NAMES =
      List.of(
          "quote", "QUOTE", "center", "src", "example", "export", "comment", "verse", "x", "\u0130",
          "a+b");

  private static final List<String> KEYS =
      List.of(
          "TITLE",
          "title",
          "CATEGORY",
          "FILETAGS",
          "TODO",
          "SEQ_TODO",
          "TYP_TODO",
          "TAGS",
          "PRIORITIES",
          "PROPERTY",
          "ARCHIVE",
          "STARTUP",
          "LINK",
          "NAME",
          "TBLFM",
          "a:b",
          ":",
          "begin_",
          "\u00E9");

  private final RandomGenerator random;
  private final StringBuilder out = new StringBuilder();

  private OrgGrammar(RandomGenerator random) {
    this.random = random;
  }

  static String document(RandomGenerator random) {
    OrgGrammar grammar = new OrgGrammar(random);
    grammar.writeDocument();
    return grammar.finish();
  }

  /** Returns a text with inline objects, possibly on several lines. */
  static String inline(RandomGenerator random) {
    OrgGrammar grammar = new OrgGrammar(random);
    for (int i = random.nextInt(1, 5); i > 0; i--) {
      grammar.text(0);
      if (grammar.chance(3)) {
        grammar.out.append('\n');
      }
    }
    return grammar.out.toString();
  }

  /** Returns a timestamp, often damaged, with something around it. */
  static String timestamp(RandomGenerator random) {
    OrgGrammar grammar = new OrgGrammar(random);
    for (int i = random.nextInt(1, 4); i > 0; i--) {
      grammar.timestamp();
      if (grammar.chance(3)) {
        grammar.out.append(grammar.pick(WORDS));
      }
    }
    return grammar.out.toString();
  }

  private void writeDocument() {
    if (chance(3)) {
      propertyDrawer();
    }
    elements(0, 0);
    for (int i = random.nextInt(6); i > 0; i--) {
      entry();
    }
  }

  private String finish() {
    String text = out.toString();
    switch (random.nextInt(8)) {
      case 0, 1 -> text = text.replace("\n", "\r\n");
      case 2 -> text = mixLineEndings(text);
      default -> {}
    }
    if (chance(3)) {
      text = text.stripTrailing();
    }
    return chance(8) ? "\uFEFF" + text : text;
  }

  private String mixLineEndings(String text) {
    StringBuilder mixed = new StringBuilder(text.length() + 16);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\n' && chance(2)) {
        mixed.append('\r');
      }
      mixed.append(c);
    }
    return mixed.toString();
  }

  private void entry() {
    headline();
    if (chance(2)) {
      planning();
    }
    if (chance(2)) {
      propertyDrawer();
    }
    elements(0, 0);
  }

  private void headline() {
    out.repeat("*", random.nextInt(1, 6)).append(blank());
    if (chance(2)) {
      out.append(pick(List.of("TODO", "DONE", "WAITING", "todo", "\u00C9T\u00C9"))).append(blank());
    }
    if (chance(3)) {
      out.append(pick(List.of("[#A]", "[#64]", "[#65]", "[#a]", "[#0]", "[#"))).append(blank());
    }
    if (chance(5)) {
      out.append("COMMENT").append(blank());
    }
    if (!chance(6)) {
      text(0);
    }
    if (chance(6)) {
      out.append(" [#B] ").append(chance(2) ? "COMMENT " : "").append("beta");
    }
    if (chance(3)) {
      out.append(blank()).append(pick(List.of(":a:", ":a:b_1:", "::", ":a::b:", ":\u00E9@#%:")));
    }
    endLine();
  }

  private void planning() {
    indent(chance(4) ? 2 : 0);
    for (int i = random.nextInt(1, 4); i > 0; i--) {
      out.append(pick(List.of("SCHEDULED:", "DEADLINE:", "CLOSED:", "deadline:"))).append(blank());
      if (!chance(6)) {
        timestamp();
      }
      if (i > 1) {
        out.append(blank());
      }
    }
    if (chance(6)) {
      out.append(" beta");
    }
    endLine();
  }

  private void propertyDrawer() {
    out.append(chance(6) ? ":properties:" : ":PROPERTIES:");
    endLine();
    for (int i = random.nextInt(4); i > 0; i--) {
      if (chance(12)) {
        element(1, 0);
      } else {
        out.append(pick(List.of(":ID:", ":CATEGORY:", ":K+:", ":a:b:", ":+:", ":\u00E9:", "::")))
            .append(chance(4) ? "" : blank() + pick(WORDS));
        endLine();
      }
    }
    closing(":END:");
  }

  private void elements(int depth, int indentation) {
    for (int i = random.nextInt(depth == 0 ? 6 : 4); i > 0; i--) {
      element(depth, indentation);
    }
  }

  private void element(int depth, int indentation) {
    boolean mayNest = depth < MAX_DEPTH;
    switch (random.nextInt(mayNest ? 16 : 11)) {
      case 0, 1 -> paragraph(indentation);
      case 2 -> {
        for (int i = random.nextInt(1, 4); i > 0; i--) {
          out.append(chance(4) ? " \t" : "").append('\n');
        }
      }
      case 3 -> keywordLine(indentation);
      case 4 -> line(indentation, chance(3) ? "#" : "# ");
      case 5 -> line(indentation, chance(3) ? ":" : ": ");
      case 6 -> {
        indent(indentation);
        out.repeat("-", random.nextInt(4, 8));
        endLine();
      }
      case 7 -> clock(indentation);
      case 8, 9 -> table(indentation);
      case 10 -> {
        // A headline ends whatever is open.
        if (chance(4)) {
          headline();
        } else {
          paragraph(indentation);
        }
      }
      case 11, 12 -> list(depth, indentation);
      case 13 -> drawer(depth, indentation);
      case 14 -> block(depth, indentation);
      default -> footnoteDefinition(depth);
    }
  }

  private void paragraph(int indentation) {
    for (int i = random.nextInt(1, 4); i > 0; i--) {
      line(indentation, "");
    }
  }

  private void line(int indentation, String start) {
    indent(indentation);
    out.append(start);
    text(0);
    endLine();
  }

  private void keywordLine(int indentation) {
    indent(indentation);
    out.append("#+").append(pick(KEYS)).append(chance(10) ? "" : ":");
    if (!chance(5)) {
      out.append(blank());
      text(0);
    }
    endLine();
  }

  private void clock(int indentation) {
    indent(indentation);
    out.append(pick(List.of("CLOCK:", "CLOCK:", "clock:"))).append(blank());
    boolean range = chance(2);
    if (!chance(6)) {
      out.append("[2026-12-02 Wed 07:26]");
      if (range) {
        out.append("--[2026-12-02 Wed 09:13]");
      }
    }
    if (range || chance(4)) {
      out.append(" => ").append(pick(List.of(" 1:47", "0:05", "123456789012:00", "1:4", ":30")));
    }
    endLine();
  }

  private void table(int indentation) {
    for (int row = random.nextInt(1, 5); row > 0; row--) {
      indent(indentation);
      if (chance(4)) {
        out.append(pick(List.of("|-", "|---+---|", "|-x")));
      } else {
        out.append('|');
        for (int cell = random.nextInt(4); cell > 0; cell--) {
          out.append(' ');
          if (!chance(4)) {
            text(1);
          }
          out.append(cell == 1 && chance(4) ? "" : " |");
        }
      }
      endLine();
    }
    if (chance(3)) {
      indent(indentation);
      out.append(pick(List.of("#+TBLFM: $1=2", "#+tblfm: ", "#+TBLFM:")));
      endLine();
    }
  }

  private void list(int depth, int indentation) {
    int own = indentation + (chance(4) ? 1 : 0);
    for (int item = random.nextInt(1, 4); item > 0; item--) {
      indent(own);
      out.append(pick(List.of("-", "+", "*", "1.", "2)", "-", "-", "10.")));
      out.append(chance(10) ? "" : blank());
      if (chance(6)) {
        out.append(pick(List.of("[@5] ", "[@start:3] ", "[@a] ", "[@]")));
      }
      if (chance(3)) {
        out.append(pick(List.of("[ ] ", "[X] ", "[-] ", "[x] ", "[X]")));
      }
      if (chance(5)) {
        out.append(pick(WORDS)).append(" ::").append(blank());
      }
      if (chance(4)) {
        logRecord(own);
      } else {
        if (!chance(6)) {
          text(0);
        }
        endLine();
      }
      if (chance(2)) {
        elements(depth + 1, own + 2);
      }
    }
  }

  private void logRecord(int indentation) {
    out.append(
        pick(
            List.of(
                "State \"DONE\"       from \"TODO\"       ",
                "State \"DONE\" from ",
                "Rescheduled from \"[2026-12-02 Wed]\" on ",
                "Not scheduled, was \"[2026-12-02 Wed]\" on ",
                "New deadline from \"<2026-12-02 Wed>\" on ",
                "Removed deadline, was \"\" on ",
                "Note taken on ")));
    out.append(chance(8) ? "" : "[2026-12-02 Wed 10:00]");
    if (chance(2)) {
      out.append(" \\\\");
      endLine();
      line(indentation + 2, "");
    } else {
      endLine();
    }
  }

  private void drawer(int depth, int indentation) {
    indent(indentation);
    out.append(':').append(pick(NAMES)).append(':');
    endLine();
    elements(depth + 1, indentation);
    indent(indentation);
    closing(chance(5) ? ":end: " : ":END:");
  }

  private void block(int depth, int indentation) {
    String name = pick(BLOCK_NAMES);
    indent(indentation);
    out.append(chance(4) ? "#+BEGIN_" : "#+begin_").append(name);
    if (chance(3)) {
      out.append(blank()).append(pick(WORDS));
    }
    endLine();
    elements(depth + 1, indentation);
    indent(indentation);
    closing("#+end_" + (chance(12) ? pick(BLOCK_NAMES) : name));
  }

  private void footnoteDefinition(int depth) {
    out.append("[fn:").append(pick(List.of("1", "a-b", "\u00E9", ""))).append(']');
    if (!chance(4)) {
      out.append(blank());
      text(0);
    }
    endLine();
    if (chance(2)) {
      elements(depth + 1, 0);
    }
  }

  /** Writes a closing line, or nothing: what was opened may then run to the next one or be text. */
  private void closing(String text) {
    if (!chance(7)) {
      out.append(text);
      endLine();
    }
  }

  private void text(int depth) {
    for (int i = random.nextInt(1, 6); i > 0; i--) {
      if (chance(2)) {
        out.append(pick(WORDS));
      } else {
        object(depth);
      }
      out.append(chance(8) ? "" : blank());
    }
    if (chance(300)) {
      out.repeat(pick(WORDS), random.nextInt(2_000));
    }
  }

  private void object(int depth) {
    switch (random.nextInt(9)) {
      case 0, 1 -> emphasis(depth);
      case 2, 3 -> link(depth);
      case 4 -> timestamp();
      case 5 -> out.append(pick(List.of("[1/2]", "[/]", "[50%]", "[%]", "[1/", "[1/2 ]")));
      case 6 -> out.append(pick(List.of("<<a b>>", "<<<radio>>>", "<<a", "<< a>>", "<<\u00E9>>")));
      case 7 -> {
        out.append(pick(List.of("[fn:1]", "[fn:a:", "[fn::")));
        if (out.charAt(out.length() - 1) == ':') {
          nested(depth);
          out.append(chance(6) ? "" : "]");
        }
      }
      default ->
          out.append(
              pick(
                  List.of(
                      "\\alpha",
                      "\\alpha{}",
                      "\\frac12",
                      "\\_  ",
                      "\\there4x",
                      "{{{m}}}",
                      "{{{m(a,b)}}}",
                      "{{{m(",
                      "\\e\u0301",
                      "\\a\uD83D\uDE00")));
    }
  }

  private void nested(int depth) {
    if (depth < MAX_DEPTH) {
      text(depth + 1);
    } else {
      out.append("x");
    }
  }

  private void emphasis(int depth) {
    String marker = pick(List.of("*", "/", "_", "+", "=", "~"));
    out.append(marker).append(chance(10) ? "" : "a");
    nested(depth);
    out.append(chance(10) ? "" : "b").append(chance(8) ? "" : marker);
  }

  private void link(int depth) {
    String target =
        pick(
            List.of(
                "id:AB-12",
                "file:a b.org::*T",
                "file+emacs:/x",
                "~/a",
                "#custom",
                "*Heading",
                "(ref)",
                "a b",
                "https://x.org/a_(b)",
                "mailto:a@b",
                "HTTP:x",
                "a\\]b",
                "a\\\\",
                "file:///a::b::c",
                "(",
                "#",
                "*"));
    switch (random.nextInt(5)) {
      case 0 -> out.append("[[").append(target).append("]]");
      case 1, 2 -> {
        out.append("[[").append(target).append("][");
        nested(depth);
        out.append(chance(6) ? "]" : "]]");
      }
      case 3 -> out.append('<').append(target).append(chance(6) ? "" : ">");
      default -> out.append(target);
    }
  }

  private void timestamp() {
    if (chance(8)) {
      out.append(pick(List.of("<%%(diary-float t 4 2)>", "<%%(a) 12:00>", "<%%(>", "<%%(a")));
      return;
    }
    stamp();
    if (chance(4)) {
      out.append("--");
      stamp();
    }
  }

  private void stamp() {
    boolean active = chance(2);
    out.append(active ? '<' : '[');
    out.append(pick(List.of("2026-12-02", "1970-01-15", "2026-02-30", "0000-00-00", "2026-12-2")));
    if (!chance(5)) {
      out.append(blank())
          .append(pick(List.of("Wed", "mer.", "\u6C34", "\u05D0", "x[", ".", "\uD83D\uDE00")));
    }
    if (chance(2)) {
      out.append(blank()).append(pick(List.of("13:00", "9:05", "24:30", "99:99", "7:5")));
      if (chance(2)) {
        out.append(pick(List.of("-18:00", "-9:00", "-", "-1d")));
      }
    }
    if (chance(3)) {
      out.append(blank())
          .append(pick(List.of("+1m", "++2w", ".+3d", ".+2d/4d", "+0h", "+1234567890d", "+1x")));
    }
    if (chance(4)) {
      out.append(blank()).append(pick(List.of("-3d", "--1w", "-0y", "-3")));
    }
    if (chance(10)) {
      out.append(blank()).append(pick(WORDS));
    }
    out.append(chance(20) ? "" : active != chance(20) ? ">" : "]");
  }

  private void indent(int width) {
    if (width >= 8 && chance(3)) {
      out.append('\t').repeat(" ", width - 8);
    } else {
      out.repeat(" ", width);
    }
  }

  private void endLine() {
    out.append(chance(12) ? blank() : "").append('\n');
  }

  private String blank() {
    return chance(12) ? pick(List.of("  ", "\t", " \t ", "")) : " ";
  }

  /** Returns true once in {@code n} times. */
  private boolean chance(int n) {
    return random.nextInt(n) == 0;
  }

  private <T> T pick(List<T> values) {
    return values.get(random.nextInt(values.size()));
  }
}
