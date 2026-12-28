package orgami.app.spike.editor.text;

import java.util.Locale;

/** What a token of a line is; each kind has a style class in {@code note-editor.css}. */
public enum TokenKind {
  HEADLINE,
  TODO,
  DONE,
  TAGS,
  TIMESTAMP,
  DRAWER,
  TABLE;

  public String styleClass() {
    return "org-" + name().toLowerCase(Locale.ROOT);
  }
}
