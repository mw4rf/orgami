package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The place of a value in the preferences, such as {@code view[0].name}.
 *
 * @param steps a {@code String} for a key, taken literally; an {@code Integer} for an item of an
 *     array, from 0. The first step, if there is one, is a key.
 */
public record PreferencePath(List<Object> steps) {
  static final PreferencePath ROOT = new PreferencePath(List.of());

  private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_-]+");

  public PreferencePath {
    steps = List.copyOf(steps);
    for (Object step : steps) {
      if (!(step instanceof String) && !(step instanceof Integer index && index >= 0)) {
        throw new IllegalArgumentException("neither a key nor an index: " + step);
      }
    }
    if (!steps.isEmpty() && !(steps.getFirst() instanceof String)) {
      throw new IllegalArgumentException("starts with an index");
    }
  }

  /** Returns the path made of these keys, each taken literally: a dot does not separate. */
  public static PreferencePath of(String... keys) {
    return new PreferencePath(List.of((Object[]) keys));
  }

  /** Returns the path of a key in the table at this path. */
  public PreferencePath key(String key) {
    return then(key);
  }

  /** Returns the path of an item, from 0, in the array at this path. */
  public PreferencePath item(int index) {
    return then(index);
  }

  private PreferencePath then(Object step) {
    List<Object> longer = new ArrayList<>(steps);
    longer.add(step);
    return new PreferencePath(longer);
  }

  @Override
  public String toString() {
    StringBuilder text = new StringBuilder();
    for (Object step : steps) {
      if (step instanceof String key) {
        text.append(text.isEmpty() ? "" : ".");
        text.append(BARE_KEY.matcher(key).matches() ? key : '"' + key + '"');
      } else {
        text.append('[').append(step).append(']');
      }
    }
    return text.toString();
  }
}
