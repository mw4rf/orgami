package orgami.engine.links;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.text.Span;

/**
 * A place that holds the title of an entry or of a file without being a link.
 *
 * @param file the file that has it, as it was searched
 * @param entry the entry that has it in its title or its body; nothing before the first headline
 * @param words the words of the title, which may go over the end of a line
 * @param context what to show around them: the title that has them, or else their whole lines,
 *     without the last line ending
 */
public record Mention(FileOutline file, Optional<EntryInfo> entry, Span words, Span context) {
  public Mention {
    Objects.requireNonNull(file);
    Objects.requireNonNull(entry);
    Objects.requireNonNull(words);
    Objects.requireNonNull(context);
  }

  /** Whether the words are in the title of the entry. */
  public boolean inTitle() {
    return entry
        .flatMap(one -> one.entry().headline().title())
        .filter(title -> title.start() <= words.start() && words.end() <= title.end())
        .isPresent();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Mention[words=" + words + "]";
  }
}
