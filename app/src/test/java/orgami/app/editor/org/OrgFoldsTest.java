package orgami.app.editor.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.EditorControl;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;

/** What the folds hide after any edit, and that neither they nor the styles change the text. */
@ExtendWith(HeadlessFx.class)
class OrgFoldsTest {
  private static final List<String> FRAGMENTS =
      List.of(
          "word",
          "\n",
          "* ",
          "\n* new\n",
          "\n*** new\n",
          ":END:\n",
          ":NOTES:\n",
          "#+begin_quote\n",
          "#+end_quote\n",
          "#+begin_src java\n",
          "\n\n",
          "\r\n");

  private static EditorControl editor() {
    EditorControl editor = new EditorControl(Messages.load(Messages.Language.ENGLISH));
    OrgMode.install(editor, OrgSample.SETTINGS);
    return editor;
  }

  /** A fold that hides anything else would hide it for ever, as its line could not open it. */
  @Test
  void afterAnyEditAFoldHidesWhatItsLineHasBelowIt() {
    HeadlessFx.run(() -> {
      EditorControl editor = editor();
      TextDocument document = editor.document();
      int seen = 0;
      for (int seed = 0; seed < 40; seed++) {
        Random random = new Random(seed);
        // In a file with mixed line ends, a carriage return makes another line of an end.
        editor.load(seed % 2 == 0 ? OrgSample.TEXT : OrgSample.TEXT.replace("\n", "\r\n"));
        for (int step = 0; step < 60; step++) {
          if (random.nextInt(3) == 0) {
            int line = random.nextInt(document.lineCount());
            OptionalInt last = new OrgText(document, OrgSample.SETTINGS).lastOfFold(line);
            last.ifPresent(end -> editor.fold(line, end));
          } else if (random.nextInt(8) == 0) {
            editor.undo();
          } else {
            edit(editor, random);
          }
          OrgText fresh = new OrgText(document, OrgSample.SETTINGS);
          for (int header : document.foldHeaders()) {
            seen++;
            assertEquals(
                fresh.lastOfFold(header),
                document.foldOf(header),
                "seed " + seed + ", step " + step + ", line " + header);
          }
        }
      }
      assertTrue(seen > 1_000, "folds seen: " + seen);
    });
  }

  private static void edit(EditorControl editor, Random random) {
    TextDocument document = editor.document();
    int line = random.nextInt(document.lineCount());
    int endLine = Math.min(document.lineCount() - 1, line + random.nextInt(3));
    boolean atStart = random.nextBoolean();
    TextPoint start = atStart ? new TextPoint(line, 0) : document.endOf(line);
    TextPoint end = random.nextInt(3) > 0 ? start : new TextPoint(endLine, 0);
    editor.replace(
        start,
        start.compareTo(end) < 0 ? end : start,
        FRAGMENTS.get(random.nextInt(FRAGMENTS.size())));
  }

  /** The exact-text guarantee of the editor, with everything folded and every line styled. */
  @Test
  void neitherStylesNorFoldsChangeTheText() throws IOException {
    List<Path> files;
    try (Stream<Path> found = Files.walk(Path.of("../fixtures"))) {
      files = found.filter(file -> file.toString().endsWith(".org")).toList();
    }
    assertTrue(files.size() >= 15, "fixtures found: " + files.size());
    for (Path file : files) {
      String text = Files.readString(file, StandardCharsets.UTF_8);
      boolean same =
          HeadlessFx.call(() -> {
            EditorControl editor = editor();
            editor.load(text);
            OrgText styler = new OrgText(editor.document(), OrgSample.SETTINGS);
            for (int line = 0; line < editor.document().lineCount(); line++) {
              styler.style(editor.document(), line);
              int header = line;
              styler.lastOfFold(line).ifPresent(last -> editor.fold(header, last));
            }
            boolean kept = editor.text().equals(text);
            List.copyOf(editor.document().foldHeaders()).forEach(editor::unfold);
            return kept && editor.text().equals(text);
          });
      assertTrue(same, "changed: " + file.getFileName());
    }
  }
}
