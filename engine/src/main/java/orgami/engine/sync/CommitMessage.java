package orgami.engine.sync;

import java.time.LocalDateTime;
import java.util.function.Supplier;
import orgami.engine.preferences.Placeholders;

/**
 * The message of a commit, made when the commit is.
 *
 * @param text that of {@code git.commit_message}, with its words in braces; nothing else is added
 * @param now gives the time of this machine
 * @param host gives the name of this machine; asked only if the text wants it
 */
public record CommitMessage(String text, Supplier<LocalDateTime> now, Supplier<String> host) {
  /** What {@code {summary}} stands for as long as the changes are not counted (M15-T12). */
  private static final String SUMMARY = "update";

  /**
   * @throws IllegalArgumentException if the text is blank or has a NUL character
   */
  public CommitMessage {
    if (text.isBlank() || text.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a commit message");
    }
  }

  /**
   * @param files how many files the commit has
   */
  String of(int files) {
    LocalDateTime at = now.get();
    return Placeholders.fill(
        text,
        word ->
            switch (word) {
              case "count" -> Integer.toString(files);
              case "host" -> host.get();
              case "summary" -> SUMMARY;
              default -> Placeholders.ofTime(word, at.toLocalDate(), at);
            });
  }
}
