package orgami.app.spike.editor.text;

/** A styled range of a line: columns {@code start} (included) to {@code end} (excluded). */
public record OrgToken(int start, int end, TokenKind kind) {}
