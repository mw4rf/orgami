package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import orgami.engine.links.LinkWriter;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.settings.OrgFile;

/**
 * F19: {@link ReplaceBody}. No command of Emacs does it. The cases show the links that are typed
 * into the text, which {@link LinkWriter} writes.
 */
final class F19Cases implements FeatureCases {
  /** What a user may type, structure and halves of it included. */
  private static final String[] LINES = {
    "typed",
    "  \u00E9 \uD83D\uDE00\t",
    "",
    "",
    " ",
    "- [ ] item",
    "  - nested",
    "* a",
    "** TODO [#B] b [0/1] :x:y:",
    "***** deep :x:",
    "SCHEDULED: <2026-01-05 Mon>",
    ":PROPERTIES:\n:ID: x\n:END:",
    ":LOGBOOK:\n- note\n:END:",
    ":END:",
    ":NOTES:\ntext\n:END:",
    "#+begin_src org\n,* a\n:x:\n#+end_src",
    "#+begin_quote",
    "#+end_quote",
    "#+TODO: NEXT | GONE",
    "| a | b |",
    "\r",
    "one\r",
    "two\rthree",
    "\u0000",
    "\uD83D",
    "\uFEFFx"
  };

  @Override
  public String feature() {
    return "F19";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-insert-link",
        (step, file, entry) -> {
          String link =
              LinkWriter.text(step.text(1), step.arguments().size() > 2 ? step.text(2) : "");
          String text = step.at().orElseThrow();
          String body = ReplaceBody.body(file, entry, Extent.SECTION);
          return new ReplaceBody(
              Extent.SECTION, body, body.replace(text.replace("|", ""), text.replace("|", link)));
        });
  }

  @Override
  public List<Sample> samples() {
    return List.of(F19Cases::any);
  }

  static ReplaceBody any(Random random, OrgFile file, int entry) {
    Extent extent = Extent.values()[random.nextInt(Extent.values().length)];
    String body = ReplaceBody.body(file, entry, extent);
    String before = random.nextInt(50) == 0 ? body + "x" : body;
    return new ReplaceBody(extent, before, edited(random, body));
  }

  /** Changes a few lines, as a user does between two saves. */
  private static String edited(Random random, String body) {
    if (random.nextInt(12) == 0) {
      return "";
    }
    List<String> lines = new ArrayList<>(Arrays.asList(body.split("\n", -1)));
    for (int i = 1 + random.nextInt(3); i > 0; i--) {
      int at = random.nextInt(lines.size() + 1);
      if (random.nextInt(3) == 0 && at < lines.size()) {
        lines.remove(at);
      } else {
        // The first ones are plain, so that most edits can be saved.
        int kinds = random.nextInt(3) == 0 ? LINES.length : 7;
        lines.addAll(at, List.of(LINES[random.nextInt(kinds)].split("\n", -1)));
      }
      if (lines.isEmpty()) {
        lines.add("");
      }
    }
    String text = String.join("\n", lines);
    return random.nextInt(10) == 0 ? text.replace("\n", "\r\n") : text;
  }
}
