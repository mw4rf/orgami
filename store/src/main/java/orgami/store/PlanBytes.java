package orgami.store;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;

/** The edits of a plan as edits of the bytes of the file, for the {@link Journal}. */
final class PlanBytes {
  private PlanBytes() {}

  /**
   * Returns the edits of a plan with offsets in bytes. For the inverse that {@link Journal#begin}
   * takes, the plan is the inverse one and the text is the content after the change.
   *
   * @param source the text the plan is for, without unpaired surrogate
   * @throws IllegalArgumentException if the plan does not fit the text
   */
  static List<ByteEdit> of(EditPlan plan, SourceText source) {
    plan.defectIn(source)
        .ifPresent(defect -> {
          throw new IllegalArgumentException("the edits do not fit: " + defect);
        });
    List<ByteEdit> edits = new ArrayList<>(plan.edits().size());
    int covered = 0;
    int bytes = 0;
    for (TextEdit edit : plan.edits()) {
      int start = bytes + size(source, covered, edit.start());
      int end = start + size(source, edit.start(), edit.end());
      edits.add(new ByteEdit(start, end, Utf8.encode(edit.replacement())));
      covered = edit.end();
      bytes = end;
    }
    return List.copyOf(edits);
  }

  private static int size(SourceText source, int start, int end) {
    return source.text().substring(start, end).getBytes(StandardCharsets.UTF_8).length;
  }
}
