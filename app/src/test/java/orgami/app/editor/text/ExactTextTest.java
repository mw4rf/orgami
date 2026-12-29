package orgami.app.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Every fixture and every input of the oracle, through the document and back. */
class ExactTextTest {
  // Gradle runs the tests in the directory of their module.
  private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

  @Test
  void everyFileComesBackByteForByte() throws IOException {
    List<Path> files = files();
    assertTrue(files.size() > 1_000, "files found: " + files.size());

    List<Path> changed = new ArrayList<>();
    for (Path file : files) {
      byte[] bytes = Files.readAllBytes(file);
      if (!survives(new String(bytes, StandardCharsets.UTF_8), bytes)) {
        changed.add(ROOT.relativize(file));
      }
    }
    // Paths only: the text of a file goes in no message.
    assertEquals(List.of(), changed);
  }

  private static boolean survives(String text, byte[] bytes) {
    TextDocument document = new TextDocument();
    document.load(text);
    boolean exact = matches(document, bytes);

    int middle = document.lineCount() / 2;
    TextPoint start = new TextPoint(middle, document.line(middle).length() / 2);
    TextPoint end = document.endOf(Math.min(document.lineCount() - 1, middle + 3));
    document.replace(
        start, end, "x" + document.newLineAt(start.line()) + "\ty", Selection.at(start));
    boolean edited = !matches(document, bytes);
    document.replace(TextPoint.START, document.end(), "", Selection.START);
    document.undo();
    document.undo();
    exact &= edited && matches(document, bytes);

    // A line break of every kind that the file has is written again where it was.
    document.replace(TextPoint.START, document.end(), text + "z", Selection.START);
    document.undo();
    return exact && matches(document, bytes);
  }

  private static boolean matches(TextDocument document, byte[] bytes) {
    return java.util.Arrays.equals(document.text().getBytes(StandardCharsets.UTF_8), bytes);
  }

  private static List<Path> files() throws IOException {
    List<Path> found = new ArrayList<>();
    for (String directory : List.of("fixtures", "oracle/cases")) {
      try (Stream<Path> files = Files.walk(ROOT.resolve(directory))) {
        files
            .filter(Files::isRegularFile)
            .filter(file -> {
              String name = file.getFileName().toString();
              return (name.endsWith(".org") || name.endsWith(".org_archive"))
                  && !name.startsWith("expected");
            })
            .forEach(found::add);
      }
    }
    return found;
  }
}
