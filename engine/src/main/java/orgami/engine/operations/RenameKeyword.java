package orgami.engine.operations;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;

/**
 * Gives a task keyword another name in a whole file: on every headline that has it, and in the
 * lines that declare it, whose selection keys and logging marks stay. It is no change of state:
 * nothing is logged, closed or repeated, and the records of past changes keep the old word.
 *
 * <p>A file that declares keywords is the only one that says what its own are. One that does not
 * has those of the preferences: its headlines change only if the preferences change too.
 *
 * @param from the keyword as it is written
 * @param to refused if Org would not read it as a keyword, or if it is one of the file already
 * @param inPreferences whether the preferences are to have the new word in the place of the old one
 */
public record RenameKeyword(String from, String to, boolean inPreferences) implements Operation {
  /** The lines that declare task keywords. */
  static final List<String> DECLARATIONS = List.of("TODO", "SEQ_TODO", "TYP_TODO");

  private static final Pattern WORD = Pattern.compile("[^ \\t\\n\\x0B\\f\\r]+");

  public RenameKeyword {
    Objects.requireNonNull(from);
    Objects.requireNonNull(to);
  }

  @Override
  public String name() {
    return "rename-keyword";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  /** Returns whether Org can have a text as a task keyword. */
  public static boolean isKeyword(String text) {
    if (text.isEmpty()
        || text.equals("COMMENT")
        || text.chars()
            .anyMatch(c ->
                Character.isWhitespace(c) || Character.isISOControl(c) || "()|".indexOf(c) >= 0)) {
      return false;
    }
    Document read =
        OrgParser.parse(SourceText.of("* " + text + " a"), new SyntaxSettings(Set.of(text)));
    return read.allEntries().size() == 1
        && read.allEntries()
            .getFirst()
            .headline()
            .keyword()
            .map(read.source()::text)
            .filter(text::equals)
            .isPresent();
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    TodoKeywords keywords = situation.file().settings().keywords();
    if (!isKeyword(to)) {
      plan.refuse(Refusal.INVALID_KEYWORD, 0);
      return plan.build();
    }
    SettingLines lines = new SettingLines(document);
    if (from.equals(to) || !keywords.contains(from) || !lines.has(DECLARATIONS) && !inPreferences) {
      return new Outcome.NoChange();
    }
    if (keywords.contains(to)) {
      plan.refuse(Refusal.KEYWORD_EXISTS, 0);
      return plan.build();
    }
    int column = situation.preferences().tags().column();
    SyntaxSettings syntax = situation.file().settings().syntax();
    List<Entry> entries = document.allEntries();
    for (int i = 0; i < entries.size(); i++) {
      Headline line = Headline.of(document.source(), entries.get(i), syntax);
      if (line.line().keyword().map(word -> text(line, word)).filter(from::equals).isPresent()) {
        plan.outline(i, outline -> unread(line, outline));
        Span word = line.line().keyword().orElseThrow();
        Headline renamed = line.changed(word.start(), word.end(), to);
        plan.headline(
            i, DisplayWidth.of(from) == DisplayWidth.of(to) ? renamed : renamed.aligned(column));
      }
    }
    lines.rewrite(plan, DECLARATIONS, (_, value) -> replaced(value, from, to));
    Outcome outcome = plan.build();
    SourceText after =
        outcome instanceof Outcome.Planned(var edits)
            ? edits.apply(document.source()).text()
            : document.source();
    return outcome instanceof Outcome.Refused
        ? outcome
        : firstMisread(document, after, syntax)
            .<Outcome>map(offset -> new Outcome.Refused(Refusal.HEADLINE_READ_DIFFERENTLY, offset))
            .orElse(outcome);
  }

  private static String text(Headline line, Span part) {
    return line.text().substring(part.start(), part.end());
  }

  /**
   * Returns the structure that an entry has after the change for whoever knows the old keywords
   * only, as the gate does: the new word is the first one of its title, and what follows is no
   * longer in first position.
   */
  private EntryOutline unread(Headline line, EntryOutline outline) {
    HeadlineLine parts = line.line();
    Span word = parts.keyword().orElseThrow();
    int end = word.end();
    for (Optional<Span> part : List.of(parts.priority(), parts.commentKeyword(), parts.title())) {
      end = Math.max(end, part.map(Span::end).orElse(end));
    }
    // Only after a cookie does the word that comments an entry out count inside a title.
    boolean commented =
        parts.commentKeyword().isPresent()
            && parts.priority().isPresent()
            && parts.priority().get().start() < parts.commentKeyword().get().start();
    return outline
        .withKeyword(Optional.empty())
        .withCommented(commented)
        .withTitle(to + line.text().substring(word.end(), end));
  }

  /** Changes the word where a line declares it; what is in parentheses after it stays. */
  static String replaced(String value, String from, String to) {
    Matcher words = WORD.matcher(value);
    StringBuilder text = new StringBuilder();
    int copied = 0;
    while (words.find()) {
      String word = words.group();
      if (word.equals(from) || word.startsWith(from + "(") && word.endsWith(")")) {
        text.append(value, copied, words.start()).append(to);
        copied = words.start() + from.length();
      }
    }
    return text.append(value.substring(copied)).toString();
  }

  /**
   * Reads the new text with the new keywords, and returns the first entry that says something else
   * than before, but for the word: a title may begin with the new one.
   */
  private Optional<Integer> firstMisread(Document before, SourceText after, SyntaxSettings syntax) {
    Set<String> words = new HashSet<>(syntax.todoKeywords());
    words.remove(from);
    words.add(to);
    List<EntryOutline> old = DocumentOutline.of(before).entries();
    List<EntryOutline> now =
        DocumentOutline.of(OrgParser.parse(after, new SyntaxSettings(words))).entries();
    for (int i = 0; i < old.size(); i++) {
      EntryOutline expected =
          old.get(i).withKeyword(old.get(i).keyword().map(word -> word.equals(from) ? to : word));
      if (i >= now.size() || !expected.equals(now.get(i).withBody(expected.body()))) {
        return Optional.of(before.allEntries().get(i).span().start());
      }
    }
    return Optional.empty();
  }

  /** Returns whether a file declares its task keywords, and so has none of the preferences. */
  public static boolean declaresKeywords(OrgFile file) {
    return new SettingLines(file.document()).has(DECLARATIONS);
  }

  /**
   * Returns how many entries without a state have a title that begins with a word: they would get
   * it as their state if it became a keyword of the file.
   */
  public static int titlesBeginningWith(OrgFile file, String word) {
    Document document = file.document();
    String text = document.source().text();
    SyntaxSettings with = new SyntaxSettings(Set.of(word));
    return (int)
        document.allEntries().stream()
            .filter(entry ->
                entry.headline().keyword().isEmpty()
                    && entry
                        .headline()
                        .title()
                        .filter(title -> text.startsWith(word, title.start()))
                        .isPresent()
                    && Headline.of(document.source(), entry, with).line().keyword().isPresent())
            .count();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "RenameKeyword[inPreferences=" + inPreferences + "]";
  }
}
