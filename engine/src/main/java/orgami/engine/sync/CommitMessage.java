package orgami.engine.sync;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import orgami.engine.preferences.Placeholders;
import orgami.store.JournaledWrite;

/**
 * The message of a commit, made when the commit is.
 *
 * @param text that of {@code git.commit_message}, with its words in braces; nothing else is added
 * @param now gives the time of this machine
 * @param host gives the name of this machine; asked only if the text wants it
 * @param writes gives those of orgami since the commit before, in their order, or nothing if they
 *     are not known; asked only if the text wants the summary
 */
public record CommitMessage(
    String text,
    Supplier<LocalDateTime> now,
    Supplier<String> host,
    Supplier<Optional<List<JournaledWrite>>> writes) {
  /**
   * @throws IllegalArgumentException if the text is blank or has a NUL character
   */
  public CommitMessage {
    if (text.isBlank() || text.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a commit message");
    }
  }

  /** A message whose summary does not say what was done, because nobody knows. */
  public CommitMessage(String text, Supplier<LocalDateTime> now, Supplier<String> host) {
    this(text, now, host, Optional::empty);
  }

  /**
   * @param files those that the commit has, links resolved
   */
  String of(Collection<Path> files) {
    return filled(
        files.size(),
        () ->
            writes.get().map(them -> CommitSummary.of(them, files)).orElse(CommitSummary.UNKNOWN));
  }

  /**
   * The message where only the number of the files is known.
   *
   * @param files how many files the commit has
   */
  String of(int files) {
    return filled(files, () -> CommitSummary.UNKNOWN);
  }

  private String filled(int files, Supplier<String> summary) {
    LocalDateTime at = now.get();
    return Placeholders.fill(
        text,
        word ->
            switch (word) {
              case "count" -> Integer.toString(files);
              case "host" -> host.get();
              case "summary" -> summary.get();
              default -> Placeholders.ofTime(word, at.toLocalDate(), at);
            });
  }
}
