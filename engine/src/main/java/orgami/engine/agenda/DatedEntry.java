package orgami.engine.agenda;

import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.settings.PriorityRange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.HeadlineLine;

/**
 * What the agenda needs of an entry that has dates.
 *
 * @param priority the number by which Org sorts, from {@link EntryInfo#prioritySortValue}
 * @param timeText the headline as it is searched for a time of day: without its timestamps, and
 *     with the inherited tags before its own
 */
record DatedEntry(EntryInfo info, boolean done, long priority, String timeText) {
  private static final Pattern TIMESTAMP =
      Pattern.compile("[<\\[][0-9]{4}-[0-9]{2}-[0-9]{2}(?: [^\\n]*?)?[\\]>]");

  static DatedEntry of(EntryInfo info) {
    return new DatedEntry(info, isDone(info), priority(info), timeText(info));
  }

  static boolean isDone(EntryInfo info) {
    return info.state().filter(EntryInfo.State.DONE::equals).isPresent();
  }

  /** The agenda does not read a cookie in lower case (oracle {@code agenda/letter-case.org}). */
  private static long priority(EntryInfo info) {
    SourceText source = source(info);
    boolean lowerCase =
        info.entry()
            .headline()
            .priority()
            .filter(cookie -> Character.isLowerCase(source.charAt(cookie.start() + 2)))
            .isPresent();
    PriorityRange range = info.file().settings().priorities();
    return lowerCase ? range.sortValue(range.standard()) : info.prioritySortValue();
  }

  private static String timeText(EntryInfo info) {
    SourceText source = source(info);
    HeadlineLine headline = info.entry().headline();
    int start = headline.span().start() + headline.level();
    int end = source.lineContentEnd(info.line());
    String text = source.text(new Span(start, headline.tags().map(Span::start).orElse(end)));
    if (!info.tags().isEmpty()) {
      text += " :" + String.join(":", info.tags()) + ":";
    }
    return withoutTimestamps(text);
  }

  /** Returns what is searched for a time of day in a title or in the text of a diary line. */
  static String withoutTimestamps(String text) {
    return text.indexOf('<') < 0 && text.indexOf('[') < 0
        ? text
        : TIMESTAMP.matcher(text).replaceAll("");
  }

  private static SourceText source(EntryInfo info) {
    return info.file().document().source();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return info.toString();
  }
}
