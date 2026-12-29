package orgami.app.editor.keys;

/** What the keys do at the moment, which a modal profile changes. */
public enum KeyMode {
  /** Characters go in the text: the only mode of the profiles without modes. */
  TEXT(""),
  NORMAL("editor.mode.normal"),
  INSERT("editor.mode.insert"),
  VISUAL("editor.mode.visual"),
  VISUAL_LINE("editor.mode.visual-line");

  private final String message;

  KeyMode(String message) {
    this.message = message;
  }

  /** The key of its name in the messages; empty for {@link #TEXT}, which has none. */
  String message() {
    return message;
  }

  /** Whether a character that is typed goes in the text. */
  public boolean writes() {
    return this == TEXT || this == INSERT;
  }

  public boolean isVisual() {
    return this == VISUAL || this == VISUAL_LINE;
  }
}
