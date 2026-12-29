package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.EditorParts;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.When;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;

/** Writes a timestamp at the caret, or over the one that is there. */
final class InsertedTimestamp {
  private static final Pattern SEXP = Pattern.compile("[\\[<]%%\\([^>\\n]*[\\]>]");

  private final Frame frame;

  InsertedTimestamp(Frame frame) {
    this.frame = frame;
  }

  EditResult result(boolean active, When when) {
    int caret = frame.caret();
    FormatPreferences format = frame.editor().preferences().format();
    Optional<Refusal> defect = EditorParts.defect(when, format);
    if (defect.isPresent()) {
      return frame.refused(defect.get(), caret);
    }
    String stamp = EditorParts.stamp(active, when, format);
    if (find(SEXP).stream().anyMatch(it -> it.start() < caret && caret < it.end())) {
      return frame.refused(OfEditor.UNCLEAR_ELEMENT, caret);
    }
    Optional<Span> old = touched();
    if (old.isEmpty()) {
      return edit(new Span(caret, caret), stamp, stamp.length());
    }
    Optional<String> kept = EditorParts.keptCookies(frame.document().source().text(old.get()));
    if (kept.isEmpty()) {
      return frame.refused(Refusal.UNUSUAL_TIMESTAMP, old.get().start());
    }
    // The caret stays where Emacs has written the repeater (oracle
    // edit-structure-stamp-replace-repeater-only).
    int inside = stamp.length() - 1;
    return kept.get().isEmpty()
        ? edit(old.get(), stamp, stamp.length())
        : edit(
            old.get(),
            stamp.substring(0, inside) + kept.get() + stamp.substring(inside),
            inside + kept.get().length());
  }

  private EditResult edit(Span place, String text, int caret) {
    Shape shape = Shape.of(frame.document());
    return frame.edits(
        List.of(TextEdit.replace(place, text)),
        place.start() + caret,
        file -> Shape.of(file).hasSameFrame(shape));
  }

  /** The first timestamp that the caret is in or next to; between those of a range, the second. */
  private Optional<Span> touched() {
    int caret = frame.caret();
    List<Span> stamps = find(HeadlineParts.STAMP);
    for (int i = 0; i < stamps.size(); i++) {
      Span stamp = stamps.get(i);
      if (stamp.start() <= caret && caret <= stamp.end()) {
        return Optional.of(stamp);
      }
      if (caret < stamp.start()) {
        // Oracle edit-structure-stamp-replace-range-middle.
        boolean range =
            i > 0
                && frame
                    .document()
                    .source()
                    .text(new Span(stamps.get(i - 1).end(), stamp.start()))
                    .equals("--");
        return range ? Optional.of(stamp) : Optional.empty();
      }
    }
    return Optional.empty();
  }

  private List<Span> find(Pattern what) {
    int start = frame.lines().start(frame.caret());
    Matcher found = what.matcher(frame.lines().text(frame.caret()));
    List<Span> places = new ArrayList<>();
    while (found.find()) {
      places.add(new Span(start + found.start(), start + found.end()));
    }
    return places;
  }
}
