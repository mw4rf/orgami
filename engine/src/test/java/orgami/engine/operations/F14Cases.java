package orgami.engine.operations;

import static java.util.Map.entry;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/** F14: {@link Archiving}, {@link ArchiveToSibling} and {@link ToggleArchiveTag}. */
final class F14Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F14";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-archive-to-archive-sibling", (_, _, _) -> new ArchiveToSibling(),
        "org-toggle-archive-tag", (_, _, _) -> new ToggleArchiveTag());
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of("org-archive-subtree", F14Cases::archive);
  }

  /** Does what the interface does with an entry that the user archives. */
  private static List<FileChange> archive(Step step, CaseFiles files) {
    int entry = files.entry();
    return switch (Archiving.of(files.file(), entry, files.home())) {
      case Archiving.InTwoFiles two -> {
        Path org = CaseFiles.directory(files.home());
        String archive = WrittenPath.of(org.relativize(two.archive()));
        yield List.of(
            FileChange.onFile(archive, two.add(files.exists(archive))),
            FileChange.onEntry(step.file(), entry, two.remove()));
      }
      case Archiving.InOneFile(Operation operation) ->
          List.of(FileChange.onEntry(step.file(), entry, operation));
      // The operation on the entry gives the same reason.
      case Archiving.Impossible _ ->
          List.of(FileChange.onEntry(step.file(), entry, new ArchiveInFile(files.home())));
    };
  }

  /**
   * The archive files at whose end the entry goes: another last line changes the blank lines, and
   * another last entry the place.
   */
  private static final Set<String> AT_THE_END =
      Set.of(
          "archive-existing-file",
          "archive-existing-file-blank-end",
          "archive-existing-file-byte-order-mark",
          "archive-location-heading-similar");

  /** The day ends the archive file: with another entry there, a blank line follows. */
  private static final Set<String> AT_THE_END_OF_THE_TREE =
      Set.of("archive-location-datetree-blank-always", "archive-location-datetree-end-of-file");

  /** The cases in which the entry goes to the end of its own file. */
  private static final Set<String> AT_THE_END_OF_ITS_FILE =
      Set.of(
          "archive-location-heading-same-file-created",
          "archive-location-datetree-same-file",
          "archive-location-same-file",
          "archive-location-same-file-last",
          "archive-sibling-top-level");

  /** The entry stays where it is. */
  private static boolean stays(OperationCase one) {
    return one.steps().getFirst().command().equals("org-toggle-archive-tag")
        || one.unchanged() && !one.name().equals("archive-reversed-same-file-first");
  }

  /** Nothing is left in the file of the entry. */
  private static boolean leavesNothing(OperationCase one) {
    return one.expected(one.profiles().getFirst()).isEmpty();
  }

  /**
   * Lines with a carriage return of their own are not archived: the other file would get it. In an
   * archive with such lines, the blank lines and the dates are not those of the case either. And a
   * file must keep a line of each ending, or the change is refused.
   */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    if (stays(one)) {
      return true;
    }
    boolean own = file.equals(OperationCase.INPUT);
    boolean atTheEnd = (own ? AT_THE_END_OF_ITS_FILE : AT_THE_END).contains(one.name());
    return switch (variant) {
      case CRLF, BYTE_ORDER_MARK -> true;
      case NO_FINAL_NEWLINE -> !atTheEnd;
      case MIXED ->
          !atTheEnd && !AT_THE_END_OF_THE_TREE.contains(one.name()) && !(own && leavesNothing(one));
      case MIXED_CARRIAGE_RETURNS -> false;
    };
  }

  /** What is inside the entry goes to the archive with it, and not to the end of its file. */
  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return switch (neighbours) {
      case BEFORE -> !one.name().startsWith("archive-reversed-same-file");
      case AFTER -> !AT_THE_END_OF_ITS_FILE.contains(one.name()) && !leavesNothing(one);
      case INSIDE -> stays(one);
    };
  }

  /**
   * Emacs counts for the parent of the headline that follows, or of the last one, and orgami for
   * that of the entry. And Emacs takes the copy away again if it is directly above the entry, or
   * where the entry was.
   */
  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        // Emacs makes a task of the headline above.
        entry(
            "archive-location-heading-tab-after-keyword",
            Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY)),
        entry(
            "archive-reversed-same-file-first",
            everywhere(
                """
                Text.
                * Walk
                :PROPERTIES:
                :ARCHIVE_TIME: 2024-02-29 Thu 14:05
                :ARCHIVE_FILE: ~/oracle/input.org
                :ARCHIVE_CATEGORY: input
                :END:
                * B
                """)),
        entry("archive-parent-cookie-last-child", everywhere("* Plan [0/0] :t:\n* B\n")),
        entry(
            "archive-olpath-forms",
            everywhere("* TODO [#A] COMMENT Plan [/] [50%] x\n** [[id:y]] and [[id:z][Shed]]\n")),
        entry(
            "archive-location-heading-just-before",
            everywhere(
                """
                * Finished
                ** One

                ** Walk
                :PROPERTIES:
                :ARCHIVE_TIME: 2024-02-29 Thu 14:05
                :ARCHIVE_FILE: ~/oracle/input.org
                :ARCHIVE_CATEGORY: input
                :END:
                Text.
                * B
                """)),
        entry(
            "archive-parent-cookie-of-another",
            everywhere("* Top [5/9]\n** Plan [0/0]\n** TODO Run\n")),
        entry(
            "archive-parent-cookie-of-next", everywhere("* Plan [0/0]\n* B [5/9]\n** TODO Run\n")));
  }

  private static Deviation everywhere(String text) {
    Map<String, String> files = Map.of(OperationCase.INPUT, text);
    return new Deviation(
        Map.of("org-defaults", files, "sample-preferences", files), Optional.empty(), true);
  }

  /** The halves of an archiving, the first one into the file itself, as if it were the archive. */
  @Override
  public List<Sample> samples() {
    return List.of(
        F14Cases::anyAddition,
        (_, file, entry) -> new RemoveArchived(ArchivedEntry.of(file, entry, HOME).original()),
        (_, _, _) -> new ArchiveToSibling(),
        (_, _, _) -> new ToggleArchiveTag());
  }

  static final Path HOME = Path.of("/home/oracle").toAbsolutePath();

  /** Headings that the generated files have, and some that they do not. */
  static final List<String> LOCATIONS =
      List.of(
          "::",
          "::* a",
          "::* Plan",
          "::** TODO [#B] b [0/1]",
          "::*** HOLD a",
          "::datetree/",
          "::datetree/* a");

  private static Operation anyAddition(java.util.Random random, OrgFile file, int entry) {
    String location = LOCATIONS.get(random.nextInt(LOCATIONS.size()));
    return new AddToArchive(
        ArchivedEntry.of(file, entry, HOME),
        ArchiveLocation.of("archive.org" + location, file.path(), HOME).orElseThrow(),
        false);
  }

  @Override
  public Map<String, String> notReplayed() {
    return Map.of(
        "archive-location-missing-directory",
        "the coordinator refuses to create a directory, see ArchivingTest",
        "archive-location-org-extension-capitals",
        "the file is in no workspace that has *.org only, see ArchivingTest");
  }
}
