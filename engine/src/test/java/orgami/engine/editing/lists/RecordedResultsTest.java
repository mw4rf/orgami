package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.ItemPlace;
import orgami.engine.operations.ListReading;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.operations.UpdateCookies;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * The commands on lists, and the operations that share their code, give what they gave before
 * M8-T09 made them linear: {@code recorded-results.txt} has a line for each text of {@link
 * RandomLists}, with a digest of every result of the commands and one of those of the operations.
 * In the last third most items have cookies.
 *
 * <p>The oracle says what is right, not this file. Where a result changes on purpose, the program
 * writes the file again.
 */
class RecordedResultsTest {
  private static final int TEXTS = RandomLists.MANY_COOKIES + 2_000;
  private static final String RECORDED = "recorded-results.txt";

  @Test
  void sameResultsAsRecorded() throws IOException {
    List<String> recorded;
    try (InputStream file = RecordedResultsTest.class.getResourceAsStream(RECORDED)) {
      recorded = new String(file.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
    }
    assertEquals(TEXTS, recorded.size());
    List<Integer> different =
        IntStream.range(0, TEXTS)
            .filter(seed -> !line(seed).equals(recorded.get(seed)))
            .boxed()
            .toList();
    assertEquals(List.of(), different, "seeds of the texts with other results");
  }

  /** Writes the file that its argument names. */
  public static void main(String[] arguments) throws IOException {
    Files.write(
        Path.of(arguments[0]),
        IntStream.range(0, TEXTS).mapToObj(RecordedResultsTest::line).toList());
  }

  private static String line(int seed) {
    ListInput input = RandomLists.input(seed);
    return digest(commands(input)) + " " + digest(operations(input));
  }

  /** Returns each command with the text and the caret after it, or why there is none. */
  static List<String> commands(ListInput input) {
    List<String> results = new ArrayList<>();
    ListEditing.COMMANDS.forEach((name, command) -> {
      ListResult result = command.apply(input);
      results.add(
          name
              + switch (result) {
                case ListResult.Edits(var edits, int caret) -> written(edits) + " " + caret;
                case ListResult.NothingToDo _ -> " nothing";
                case ListResult.Refused refused -> " " + refused;
              });
    });
    return results;
  }

  /** Returns the outcomes of the operations on the line and in the entry of the caret. */
  static List<String> operations(ListInput input) {
    Document document = ListCommands.parse(input, input.text());
    SourceText source = document.source();
    OptionalInt entry = ListReading.entryAt(document, input.caret());
    Situation situation =
        new Situation(
            new OrgFile(Path.of("list.org"), document, input.settings()),
            entry,
            input.preferences(),
            LocalDateTime.of(2024, 2, 29, 14, 5));
    List<Operation> operations = new ArrayList<>();
    int line = Math.min(source.positionAt(input.caret()).line(), source.lineCount() - 1);
    int first =
        entry.isEmpty()
            ? 0
            : source.positionAt(document.allEntries().get(entry.getAsInt()).span().start()).line();
    for (ToggleCheckbox.Change change : ToggleCheckbox.Change.values()) {
      for (boolean everyLevel : new boolean[] {false, true}) {
        for (int at : new int[] {line, first}) {
          int start = at == 0 && document.byteOrderMark().isPresent() ? 1 : source.lineStart(at);
          String text = source.text().substring(start, source.lineContentEnd(at));
          operations.add(
              new ToggleCheckbox(
                  new ItemPlace(entry.isEmpty(), at - first, text), change, everyLevel));
        }
      }
    }
    if (entry.isPresent()) {
      operations.add(new UpdateCookies(false));
      operations.add(new UpdateCookies(true));
    }
    return operations.stream().map(operation -> outcome(operation.plan(situation))).toList();
  }

  private static String outcome(Outcome outcome) {
    return switch (outcome) {
      case Outcome.Planned(var plan) ->
          written(plan.edits()) + " " + plan.regions() + " " + plan.expectedDelta();
      case Outcome.NoChange _ -> "nothing";
      case Outcome.Refused(var reason, int offset) -> reason + " " + offset;
      case Outcome.NeedsInput _ -> "question";
    };
  }

  private static String written(List<TextEdit> edits) {
    StringBuilder written = new StringBuilder();
    for (TextEdit edit : edits) {
      written
          .append(' ')
          .append(edit.start())
          .append('-')
          .append(edit.end())
          .append('<')
          .append(edit.replacement())
          .append('>');
    }
    return written.toString();
  }

  private static String digest(List<String> results) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(String.join("\n", results).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 4);
    } catch (NoSuchAlgorithmException e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }
}
