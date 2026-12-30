package orgami.engine.preferences;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import orgami.engine.phrase.Phrase;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;

/**
 * A preferences file as it is written, with what it says: for whoever shows what the file itself
 * sets and changes it. Immutable and pure.
 */
public final class PreferencesDocument {
  /** What a missing file stands for. */
  public static final PreferencesDocument EMPTY = of(new byte[0]);

  private final String text;
  private final PreferencesResult result;
  private final TomlNode.Table root;

  private PreferencesDocument(String text, PreferencesResult result) {
    this.text = text;
    this.result = result;
    TomlDocument document =
        PreferencesReader.SYNTAX.parse(text.substring(PreferencesReader.markLength(text)));
    this.root = document.root();
  }

  /** Reads the content of a file. Total: what is wrong is in {@link #result}. */
  public static PreferencesDocument of(byte[] content) {
    return new PreferencesDocument(
        new String(content, StandardCharsets.UTF_8), new PreferencesReader().read(content));
  }

  /** Returns the whole text. */
  public String text() {
    return text;
  }

  public PreferencesResult result() {
    return result;
  }

  /**
   * Returns this document with a remark on a value that it gives, which only what is around the
   * file can tell; without the value, the document as it is.
   */
  public PreferencesDocument withWarning(PreferencePath path, Phrase message) {
    return with(PreferenceProblem.Severity.WARNING, path, message);
  }

  /** Does the same for something that is not wrong. */
  public PreferencesDocument withNote(PreferencePath path, Phrase message) {
    return with(PreferenceProblem.Severity.NOTE, path, message);
  }

  private PreferencesDocument with(
      PreferenceProblem.Severity severity, PreferencePath path, Phrase message) {
    return PreferencesEditor.find(root, path.steps())
        .map(node -> {
          List<PreferenceProblem> problems = new ArrayList<>(result.problems());
          problems.add(
              new PreferenceProblem(
                  severity,
                  node.position().line(),
                  node.position().column(),
                  path.toString(),
                  message));
          problems.sort(
              Comparator.comparingInt(PreferenceProblem::line)
                  .thenComparingInt(PreferenceProblem::column));
          return new PreferencesDocument(
              text, new PreferencesResult(result.preferences(), problems));
        })
        .orElse(this);
  }

  /**
   * Returns what the file gives at a path, as a {@code String}, a {@code Long}, a {@code Double}, a
   * {@code Boolean}, a list or a map; nothing where a default applies.
   */
  public Optional<Object> value(PreferencePath path) {
    return PreferencesEditor.find(root, path.steps()).map(TomlNode::plain);
  }

  /** Makes changes, all or none; see {@link PreferencesEditor#apply}. */
  public PreferencesEdit apply(List<PreferencesChange> changes) {
    return new PreferencesEditor().apply(text, changes);
  }

  /** Two documents are equal if they are written alike. */
  @Override
  public boolean equals(Object other) {
    return other instanceof PreferencesDocument document && document.text.equals(text);
  }

  @Override
  public int hashCode() {
    return text.hashCode();
  }

  /** Describes the size only: the file may name folders and projects. */
  @Override
  public String toString() {
    return "PreferencesDocument[" + text.length() + " characters]";
  }
}
