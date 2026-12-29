package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;

/**
 * Replaces the title of an entry (plan/FIDELITY.md, F08), as {@code org-edit-headline} does: the
 * keyword, the priority cookie before the title and the tags stay, and the tags are aligned. For
 * Org the title includes the word that comments the entry out (oracle {@code title-comment}) and a
 * cookie that is not before it (oracle {@code title-priority-in-title}): they go with the old one.
 *
 * <p>Where Emacs writes a title that starts with a keyword or a cookie or ends with tags as it is
 * (oracle {@code title-keyword-like}, {@code title-cookie-like}, {@code title-tags-like}), this
 * refuses: the entry would get another title than the one asked for.
 *
 * @param title the blanks around it are left out; possibly empty
 */
public record SetTitle(String title) implements Operation {
  public SetTitle {
    Objects.requireNonNull(title);
  }

  @Override
  public String name() {
    return "set-title";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    SourceText source = plan.document().source();
    Entry entry = plan.document().allEntries().get(target);
    Headline line = Headline.of(source, entry, situation.file().settings().syntax());
    int offset = Headline.place(source, entry).start();
    if (PropertyRules.hasLineBreak(title)) {
      plan.refuse(Refusal.TITLE_OF_SEVERAL_LINES, offset);
      return plan.build();
    }
    // In a file with mixed line endings it is the last character of the title, and stays.
    String ending = line.text().endsWith("\r") ? "\r" : "";
    String wanted = PropertyDrawer.trimmed(title);
    if (line.title().equals(wanted + ending)) {
      return new Outcome.NoChange();
    }
    if (line.hasTabBeforeKeyword()) {
      plan.refuse(Refusal.TAB_BEFORE_KEYWORD, offset);
      return plan.build();
    }
    if (losesPriority(line)) {
      plan.refuse(Refusal.PRIORITY_IN_TITLE, offset);
      return plan.build();
    }
    Optional<String> priority = priority(line, wanted);
    plan.outline(
        target,
        outline -> outline.withTitle(wanted + ending).withPriority(priority).withCommented(false));
    Headline whole = line.changed(line.text().length() - ending.length(), line.text().length(), "");
    Headline changed =
        beforeTitle(whole).withTitle(wanted).aligned(situation.preferences().tags().column());
    if (!changed.matches(plan.outline(target).withTitle(wanted))) {
      // Also where the carriage return would hide it from the reader of the whole line.
      plan.refuse(Refusal.HEADLINE_READ_DIFFERENTLY, offset);
    }
    int end = changed.text().length();
    plan.headline(target, changed.changed(end, end, ending));
    return plan.build();
  }

  /** The cookie before the title stays; one inside does if the new title has it too. */
  private static Optional<String> priority(Headline line, String wanted) {
    HeadlineLine parts = line.line();
    Optional<String> cookie =
        parts.priority().map(span -> line.text().substring(span.start(), span.end()));
    return cookie.filter(text -> parts.priorityIsFirst() || wanted.contains(text));
  }

  /** Returns whether Emacs has the first cookie in the title (oracle title-lower-case-cookie). */
  private static boolean losesPriority(Headline line) {
    HeadlineLine parts = line.line();
    if (!parts.priorityIsFirst() || parts.title().isEmpty()) {
      return false;
    }
    int end = parts.priority().orElseThrow().end();
    char value = line.text().charAt(end - 2);
    return value >= 'a' && value <= 'z' || line.text().charAt(end) != ' ';
  }

  /**
   * Removes what Emacs takes for a part of the old title although orgami does not: a tab and the
   * blanks after it (oracle {@code title-tab-before}). Without a title, the new one goes one space
   * after what precedes it (oracle {@code title-from-empty-spaces}, {@code
   * title-from-empty-bare-spaces}).
   */
  private static Headline beforeTitle(Headline line) {
    HeadlineLine parts = line.line();
    String text = line.text();
    int start =
        parts.priorityIsFirst()
            ? parts.priority().orElseThrow().end()
            : parts.keyword().map(Span::end).orElse(parts.level());
    if (parts.title().isPresent()) {
      int end = parts.commentKeyword().or(parts::title).orElseThrow().start();
      int tab = text.substring(0, end).indexOf('\t', start);
      return tab < 0 ? line : line.changed(tab, end, "");
    }
    // An entry can be commented out and have no title.
    return parts.commented()
        ? line
        : line.changed(start, parts.tags().map(Span::start).orElse(text.length()), " ");
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "SetTitle[length=" + title.length() + "]";
  }
}
