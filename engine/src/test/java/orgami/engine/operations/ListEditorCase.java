package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;

/**
 * A case {@code edit-list-*} under one profile: the caret is where the bar of {@code :at} is, and
 * Emacs left it where {@code :type} wrote the mark.
 *
 * @param prefix 0, 4 or 16
 * @param fails whether Emacs ended the command with an error
 */
public record ListEditorCase(
    String name,
    String profile,
    Preferences preferences,
    String command,
    boolean arguments,
    long prefix,
    boolean fails,
    String input,
    int caret,
    String expected,
    int expectedCaret) {
  private static final String MARK = "<!>";

  public static List<ListEditorCase> all() {
    return OperationCase.all().values().stream()
        .filter(one -> one.name().startsWith("edit-list-"))
        .flatMap(one -> one.profiles().stream().map(profile -> of(one, profile)))
        .toList();
  }

  private static ListEditorCase of(OperationCase one, String profile) {
    Step step = one.steps().getFirst();
    String at = step.at().orElseThrow();
    int bar = at.indexOf('|');
    String around = at.substring(0, bar) + at.substring(bar + 1);
    String input = one.input();
    int place = input.indexOf(around);
    if (place < 0 || input.indexOf(around, place + 1) >= 0) {
      throw new IllegalArgumentException(one.name());
    }
    String expected = one.expected(profile);
    int mark = expected.indexOf(MARK);
    return new ListEditorCase(
        one.name(),
        profile,
        Profiles.preferences(profile, one.settings()),
        step.command(),
        !step.arguments().isEmpty(),
        prefix(step.prefix()),
        one.fails(),
        input,
        place + bar,
        mark < 0 ? expected : expected.replace(MARK, ""),
        mark < 0 ? place + bar : mark);
  }

  private static long prefix(Optional<Object> prefix) {
    return prefix.map(value -> (Long) ((List<?>) value).getFirst()).orElse(0L);
  }

  @Override
  public String toString() {
    return name + " " + profile;
  }
}
