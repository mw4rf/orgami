package orgami.engine.sync;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The settings of git that can make a plain {@code git push} a forced one: a reference
 * specification that starts with {@code +}, and a mirror.
 *
 * @param settings the answer of {@code git config -z --get-regexp}: name, newline and value; no
 *     newline if there is no value, which means true
 */
record PushSettings(List<String> settings) {
  /** The names to ask git for. */
  static final String NAMES =
      "^(remote\\..*\\.(push|mirror)|branch\\..*\\.(remote|pushremote)|remote\\.pushdefault)$";

  boolean isForced(String branch) {
    String remote =
        last("branch." + branch + ".pushremote")
            .or(() -> last("remote.pushdefault"))
            .or(() -> last("branch." + branch + ".remote"))
            .orElse("origin");
    boolean mirror =
        last("remote." + remote + ".mirror")
            .map(value -> value.toLowerCase(Locale.ROOT))
            .filter(value -> !List.of("false", "no", "off", "0", "").contains(value))
            .isPresent();
    return mirror || values("remote." + remote + ".push").stream().anyMatch(v -> v.startsWith("+"));
  }

  private Optional<String> last(String name) {
    List<String> values = values(name);
    return values.isEmpty() ? Optional.empty() : Optional.of(values.getLast());
  }

  private List<String> values(String name) {
    return settings.stream()
        .map(setting -> setting.split("\n", 2))
        .filter(parts -> parts[0].equals(name))
        .map(parts -> parts.length == 2 ? parts[1] : "true")
        .toList();
  }
}
