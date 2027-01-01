package orgami.engine.preferences;

import java.util.Optional;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;

/**
 * A TOML text whose keys have no scheme, such as the file where the application remembers its
 * window. Immutable and pure. What is not asked for or set stays as it is written, comments and
 * unknown keys included.
 */
public final class StateDocument {
  public static final StateDocument EMPTY = new StateDocument("");

  private final String text;
  private final TomlNode.Table root;

  private StateDocument(String text) {
    this.text = text;
    this.root = PreferencesReader.SYNTAX.parse(text).root();
  }

  /** Reads a text; nothing if it is not valid TOML. */
  public static Optional<StateDocument> parse(String text) {
    TomlDocument document = PreferencesReader.SYNTAX.parse(text);
    return document.errors().isEmpty() ? Optional.of(new StateDocument(text)) : Optional.empty();
  }

  /** Returns a value as a {@code String}, a {@code Long}, a {@code Double}, a list and so on. */
  public Optional<Object> value(PreferencePath path) {
    return PreferencesEditor.find(root, path.steps()).map(TomlNode::plain);
  }

  /**
   * Returns a document where one value is another one.
   *
   * @param value a {@code String}, {@code Long}, {@code Double}, {@code Boolean} or a list of them
   * @throws IllegalArgumentException if that cannot be done without changing something else
   */
  public StateDocument with(PreferencePath path, Object value) {
    String changed;
    try {
      changed = PreferencesReader.SYNTAX.set(text, path.steps(), value);
    } catch (IndexOutOfBoundsException e) {
      throw new IllegalArgumentException(path + " cannot be set", e);
    }
    if (!PreferencesEditor.isExactly(text, changed, path.steps(), value)) {
      throw new IllegalArgumentException(path + " cannot be set");
    }
    return new StateDocument(changed);
  }

  /**
   * Returns a document without one key and the comments that belong to it; this document if it has
   * no such key. The table that had the key stays, be it empty.
   *
   * @throws IllegalArgumentException if that cannot be done without changing something else
   */
  public StateDocument without(PreferencePath path) {
    if (value(path).isEmpty()) {
      return this;
    }
    String changed = PreferencesReader.SYNTAX.remove(text, path.steps());
    if (!PreferencesEditor.isExactly(text, changed, new PreferencesChange.Remove(path))) {
      throw new IllegalArgumentException(path + " cannot be removed");
    }
    return new StateDocument(changed);
  }

  public String text() {
    return text;
  }

  @Override
  public String toString() {
    return "StateDocument[length=" + text.length() + "]";
  }
}
