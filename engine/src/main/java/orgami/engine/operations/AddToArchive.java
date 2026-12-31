package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import orgami.engine.preferences.ArchivePreferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;

/**
 * Puts an entry into the archive file that its location names, the first half of archiving
 * (plan/FIDELITY.md, F14). {@link Archiving} makes it.
 *
 * @param isNew whether the file is to be created: it then says where its entries come from, which
 *     an empty file that exists does not (oracle {@code archive-new-file}, {@code
 *     archive-existing-file-empty})
 */
record AddToArchive(ArchivedEntry entry, ArchiveLocation location, boolean isNew)
    implements Operation {
  @Override
  public String name() {
    return "archive-add";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public boolean writesArchives() {
    return true;
  }

  @Override
  public Outcome plan(Situation situation) {
    OrgFile file = situation.file();
    ArchivePreferences rules = situation.preferences().archive();
    if (isNew && file.document().source().length() > 0) {
      return new Outcome.Refused(Refusal.FILE_HAS_TEXT, 0);
    }
    if (location.dateTree() && entry.closedIsUnusual()) {
      return new Outcome.Refused(Refusal.UNUSUAL_PLANNING_LINE, 0);
    }
    String fileName = file.path().getFileName().toString();
    if (hasExtensionAfterOrg(fileName)) {
      return new Outcome.Refused(Refusal.UNUSUAL_ARCHIVE_NAME, 0);
    }
    SyntaxSettings syntax = file.settings().syntax();
    List<String> header = ArchivePlace.header(entry, fileName, isNew, rules.fileHeader());
    if (!isPlain(header, syntax)) {
      return new Outcome.Refused(Refusal.UNUSUAL_ARCHIVE_NAME, 0);
    }
    PlanBuilder plan = new PlanBuilder(file.document());
    ArchivePlace place =
        ArchivePlace.find(
            plan,
            syntax,
            situation.preferences().format(),
            location,
            entry.closed().orElse(situation.now().toLocalDate()),
            header,
            rules.newestFirst());
    if (plan.isRefused()) {
      return plan.build();
    }
    Optional<ArchivedEntry.Written> written =
        entry.written(
            plan, 0, place.level(), syntax, false, rules, situation.preferences(), situation.now());
    written.ifPresent(place::add);
    return plan.build();
  }

  /** Emacs looks at what is before such an extension to choose how to read the file. */
  private static boolean hasExtensionAfterOrg(String fileName) {
    return fileName.toLowerCase(java.util.Locale.ROOT).matches(".*\\.org[.~].*");
  }

  private static boolean isPlain(List<String> header, SyntaxSettings syntax) {
    if (header.stream().anyMatch(line -> line.matches("(?s).*\\p{Cntrl}.*"))) {
      return false;
    }
    String text = header.isEmpty() ? "" : String.join("\n", header) + "\n";
    BodyOutline outline =
        DocumentOutline.of(OrgParser.parse(SourceText.of(text), syntax)).zerothSection();
    return outline.keywords().isEmpty() && outline.unbalanced().isEmpty();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "AddToArchive[" + entry + ", isNew=" + isNew + "]";
  }
}
