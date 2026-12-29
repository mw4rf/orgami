package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;

class RestorationTest {
  private static String text(Random random) {
    String[] lines = {
      "* TODO a",
      "* a",
      "** [#B] b :x:y:",
      "* ",
      "SCHEDULED: <2026-01-05 Mon>",
      ":PROPERTIES:\n:ID: 1\n:END:",
      ":LOGBOOK:\n- x\n:END:",
      ":END:",
      "#+begin_src x\n* no\n#+end_src",
      "#+TODO: A | B",
      "text",
      "é 😀",
      ""
    };
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(9); i > 0; i--) {
      text.append(lines[random.nextInt(lines.length)]).append('\n');
    }
    if (random.nextInt(4) == 0 && !text.isEmpty()) {
      text.setLength(text.length() - 1);
    }
    return text.toString();
  }

  private static TextEdit splice(String now, String then) {
    int shorter = Math.min(now.length(), then.length());
    int start = 0;
    while (start < shorter && now.charAt(start) == then.charAt(start)) {
      start++;
    }
    int tail = 0;
    while (tail < shorter - start
        && now.charAt(now.length() - 1 - tail) == then.charAt(then.length() - 1 - tail)) {
      tail++;
    }
    return new TextEdit(start, now.length() - tail, then.substring(start, then.length() - tail));
  }

  /** Any text can be made out of any other: the gate finds the claim true. */
  @Test
  void planPassesTheGate() {
    int tried = 0;
    for (int seed = 0; seed < 5_000; seed++) {
      Random random = new Random(seed);
      String then = text(random);
      // Often close to one another, as before and after a real change.
      String now = random.nextBoolean() ? text(random) : then + text(random);
      if (now.equals(then) || FinalNewline.between(now, then) == FinalNewline.ABSENT) {
        continue;
      }
      tried++;
      Document from = Change.parse(now);
      EditPlan plan = Restoration.plan(from, Change.parse(then), List.of(splice(now, then)));
      GateVerdict verdict =
          new Gate(Change.LIMIT)
              .check(
                  new GateInput(
                      from,
                      SyntaxSettings.DEFAULTS,
                      plan,
                      SourceText.of(then),
                      new GateTarget.WholeFile()));
      assertEquals(List.of(), Change.failures(verdict), "seed " + seed);
    }
    assertTrue(tried > 3_000, "tried: " + tried);
  }

  @Test
  void untouchedEntriesAreNotClaimed() {
    Document now = Change.parse("intro\n* a\n* b\nx\n* c\n");
    Document then = Change.parse("intro\n* a\n* b\n* c\n");
    int at = now.text().indexOf("x\n");
    StructuralDelta delta =
        Restoration.plan(now, then, List.of(new TextEdit(at, at + 2, ""))).expectedDelta();
    assertTrue(delta.zerothSection().isEmpty());
    assertEquals(2, delta.entries().size());
  }

  @Test
  void finalNewlineAloneIsNoChangeOfAnEntry() {
    Document now = Change.parse("* a\n* b\nx\n");
    Document then = Change.parse("* a\n* b\nx");
    int end = now.text().length();
    StructuralDelta delta =
        Restoration.plan(now, then, List.of(new TextEdit(end - 1, end, ""))).expectedDelta();
    assertEquals(List.of(), delta.entries());
  }

  @Test
  void editsOfTheJournalBecomeEditsOfTheText() {
    String text = "é😀a\nbé\n";
    List<TextEdit> edits =
        List.of(new TextEdit(1, 3, "😀😀"), TextEdit.insert(4, "é"), new TextEdit(6, 7, ""));
    EditPlan plan = new EditPlan(edits, List.of(), StructuralDelta.of(FinalNewline.KEPT));
    List<ByteEdit> bytes = new ArrayList<>(PlanBytes.of(plan, SourceText.of(text)));
    assertEquals(edits, Restoration.edits(bytes, Utf8.encode(text)));
  }
}
