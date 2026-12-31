package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.FileOutline;
import orgami.engine.links.FoundLink;
import orgami.engine.links.LinkWriter;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.inline.Link;

/**
 * F19: {@link ReplaceBody} and {@link ChangePaths}. No command of Emacs does it. The cases show the
 * links that are typed into the text, which {@link LinkWriter} writes.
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

  private static final Pattern FILE = Pattern.compile("file:(.*?)(?:::(.*))?");

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "org-insert-link",
        (step, files) -> {
          String link =
              LinkWriter.text(target(step, files), step.arguments().size() > 2 ? step.text(2) : "");
          String text = step.at().orElseThrow();
          String body = ReplaceBody.body(files.file(), files.entry(), Extent.SECTION);
          return List.of(
              FileChange.onEntry(
                  step.file(),
                  files.entry(),
                  new ReplaceBody(
                      Extent.SECTION,
                      body,
                      body.replace(text.replace("|", ""), text.replace("|", link)))));
        });
  }

  /** The path of a file that is typed is written as the preferences say. */
  private static String target(Step step, CaseFiles files) {
    String typed = step.text(1);
    Matcher file = FILE.matcher(typed);
    return file.matches()
        ? LinkWriter.target(
            files.preferences().links().filePaths(),
            files.home(),
            files.path(step.file()),
            files.path(file.group(1)).normalize(),
            file.group(2) == null ? "" : file.group(2))
        : typed;
  }

  @Override
  public List<Sample> samples() {
    return List.of(F19Cases::any, (random, _, _) -> anyPaths(random.nextInt()));
  }

  private static final String[] PATHS = {
    "file:a.org", "file:my b.org", "./\u00E9.org", "id:x", "x"
  };

  /** Gives the links of a file other targets, wherever they are. */
  private static ChangePaths anyPaths(int seed) {
    return new ChangePaths(
        new ChangePaths.Finder() {
          @Override
          public List<ChangePaths.NewText> changes(OrgFile file) {
            Random random = new Random(seed);
            return FoundLink.all(FileOutline.of(file)).stream()
                .map(FoundLink::link)
                .filter(link -> link.form() == Link.Form.BRACKET)
                .map(link ->
                    new ChangePaths.NewText(link.target(), PATHS[random.nextInt(PATHS.length)]))
                .toList();
          }

          @Override
          public boolean isRight(OrgFile before, OrgFile after) {
            return FoundLink.all(FileOutline.of(before)).size()
                == FoundLink.all(FileOutline.of(after)).size();
          }
        });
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
