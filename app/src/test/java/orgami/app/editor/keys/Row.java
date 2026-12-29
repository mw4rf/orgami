package orgami.app.editor.keys;

import java.util.stream.Stream;

/**
 * A line of the behaviour table of a profile: from a text, some keys give another one. The signs
 * are those of {@link KeysDriver}.
 *
 * @param mode the mode after the keys, or null for the one of the start
 */
record Row(String before, String keys, String after, KeyMode mode) {
  static Row of(String before, String keys, String after) {
    return new Row(before, keys, after, null);
  }

  static Row of(String before, String keys, String after, KeyMode mode) {
    return new Row(before, keys, after, mode);
  }

  static Stream<Row> table(Row... rows) {
    return Stream.of(rows);
  }

  @Override
  public String toString() {
    return (before + "  " + keys).replace("\r", "␍").replace("\n", "⏎");
  }
}
