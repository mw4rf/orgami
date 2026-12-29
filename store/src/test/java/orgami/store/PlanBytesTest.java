package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;

class PlanBytesTest {
  @Test
  void countsBytes() {
    EditPlan plan = plan(new TextEdit(1, 3, "é"), TextEdit.insert(4, "x"), new TextEdit(5, 6, ""));

    assertEquals(
        List.of(
            new ByteEdit(2, 6, Utf8.encode("é")),
            new ByteEdit(7, 7, Utf8.encode("x")),
            new ByteEdit(9, 10, new byte[0])),
        PlanBytes.of(plan, SourceText.of("é\uD83D\uDE00aéb")));
  }

  @Test
  void refusesEditsThatDoNotFit() {
    EditPlan plan = plan(new TextEdit(0, 2, ""));

    assertThrows(IllegalArgumentException.class, () -> PlanBytes.of(plan, SourceText.of("a")));
  }

  private static EditPlan plan(TextEdit... edits) {
    return new EditPlan(List.of(edits), List.of(), StructuralDelta.of(FinalNewline.KEPT));
  }
}
