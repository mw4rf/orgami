package orgami.app.editor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.geometry.VPos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Tooltip;
import javafx.scene.text.Text;
import orgami.app.editor.LineAges.Age;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;

/**
 * The lines of a document as they were at one moment, followed while it is written: which of them
 * are still there. {@link LineAges} are found for that moment, and come later.
 *
 * <p>A change within one line costs nothing here, and one of several lines what the list of the
 * lines costs the document itself. A line is as it was as long as its text is the same.
 */
final class AgeLines {
  /**
   * A line of that moment.
   *
   * @param number of the line then; -1 for one that has come since
   */
  private record Line(int number, String text) {}

  private static final Line NEW = new Line(-1, "");

  private final TextDocument document;
  private final List<Line> lines;
  private LineAges ages;

  AgeLines(TextDocument document) {
    this.document = document;
    lines = new ArrayList<>(document.lineCount());
    for (int line = 0; line < document.lineCount(); line++) {
      lines.add(new Line(line, document.line(line)));
    }
  }

  void show(LineAges found) {
    ages = found;
  }

  /** The texts that there may be in the margin. */
  Set<String> texts() {
    return Stream.concat(ages.lines().stream(), Stream.of(ages.typed()))
        .map(Age::text)
        .collect(Collectors.toSet());
  }

  /** How old a line of the document is as it is now. */
  Age at(int line) {
    Line then = lines.get(line);
    if (!isAsBefore(line, then) || ages.lines().isEmpty()) {
      return ages.typed();
    }
    return ages.lines().get(Math.min(then.number(), ages.lines().size() - 1));
  }

  private boolean isAsBefore(int line, Line then) {
    return then.number() >= 0 && then.text().equals(document.line(line));
  }

  /** Follows a change that the document has made already. */
  void follow(TextChange change) {
    int start = change.start().line();
    int oldEnd = change.oldEnd().line();
    int newEnd = change.newEnd().line();
    if (oldEnd == newEnd && oldEnd == start) {
      return;
    }
    Line first = lines.get(start);
    Line last = lines.get(oldEnd);
    List<Line> changed = lines.subList(start, oldEnd + 1);
    changed.clear();
    changed.addAll(Collections.nCopies(newEnd - start + 1, NEW));
    // What is before the change and what is after it may be a whole line, which is as it was; or
    // become it again when the change is undone.
    boolean twoToTwo = oldEnd > start && newEnd > start;
    boolean onlyLast = !isAsBefore(start, first) && isAsBefore(newEnd, last);
    if (twoToTwo || !onlyLast) {
      lines.set(start, first);
    }
    if (twoToTwo || onlyLast) {
      lines.set(newEnd, last);
    }
  }

  /** An age in the margin. */
  static final class AgeNode extends Text {
    private final Tooltip tooltip = new Tooltip();
    private String whole = "";

    AgeNode() {
      getStyleClass().add("line-age");
      setManaged(false);
      setTextOrigin(VPos.TOP);
      setPickOnBounds(true);
      setAccessibleRole(AccessibleRole.TEXT);
      Tooltip.install(this, tooltip);
    }

    void show(Age age) {
      if (!getText().equals(age.text())) {
        setText(age.text());
      }
      tell(age.whole());
    }

    /** Tells of another age, for which there is no room. */
    void add(Age age) {
      tell(whole + "\n" + age.whole());
    }

    private void tell(String text) {
      if (!whole.equals(text)) {
        whole = text;
        tooltip.setText(text);
        setAccessibleText(text);
      }
    }

    String whole() {
      return whole;
    }
  }
}
