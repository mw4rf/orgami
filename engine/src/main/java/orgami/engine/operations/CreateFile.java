package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * Writes the first text of an Org file (plan/FIDELITY.md, F21). For {@code
 * OperationRequests.creating}: the coordinator refuses a file that exists, one outside the
 * workspace, and one whose directory does not exist.
 *
 * @param text the whole file, with {@code \n} line endings and a final newline
 */
public record CreateFile(String text) implements Operation {
  private static final String EXTENSION = ".org";

  public CreateFile {
    Objects.requireNonNull(text);
  }

  @Override
  public String name() {
    return "create-file";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document old = situation.file().document();
    if (old.source().length() > 0) {
      return new Outcome.Refused(Refusal.FILE_HAS_TEXT, 0);
    }
    if (!situation.file().path().toString().endsWith(EXTENSION)) {
      return new Outcome.Refused(Refusal.NOT_AN_ORG_NAME, 0);
    }
    if (!text.endsWith("\n")) {
      return new Outcome.Refused(Refusal.NO_FINAL_NEWLINE, 0);
    }
    if (text.indexOf('\r') >= 0 || text.startsWith("\uFEFF")) {
      return new Outcome.Refused(Refusal.UNUSUAL_NEW_TEXT, 0);
    }
    Document document = OrgParser.parse(SourceText.of(text), situation.file().settings().syntax());
    DocumentOutline outline = DocumentOutline.of(document);
    // Half a drawer or block takes what is written after it later on.
    boolean balanced =
        Stream.concat(
                Stream.of(outline.zerothSection()),
                outline.entries().stream().map(entry -> entry.body()))
            .map(BodyOutline::unbalanced)
            .allMatch(List::isEmpty);
    if (!balanced) {
      return new Outcome.Refused(Refusal.UNUSUAL_NEW_TEXT, 0);
    }
    int first =
        document.allEntries().isEmpty()
            ? text.length()
            : document.allEntries().getFirst().span().start();
    PlanBuilder plan = new PlanBuilder(old);
    if (first > 0) {
      plan.insertLines(Scope.Place.ZEROTH_SECTION, 0, lines(text.substring(0, first)));
      plan.zerothOutline(_ -> outline.zerothSection());
    }
    if (first < text.length()) {
      plan.addEntries(0, lines(text.substring(first)), outline.entries());
    }
    return plan.build();
  }

  private static List<String> lines(String text) {
    return List.of(text.substring(0, text.length() - 1).split("\n", -1));
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CreateFile[length=" + text.length() + "]";
  }
}
