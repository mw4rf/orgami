package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.CaseForm.Symbol;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.LogMode;
import orgami.engine.settings.OrgFile;
import orgami.store.EntryRef;

/** F12: {@link MoveSubtree}, {@link Refile}, {@link RefileAdd} and {@link RefileRemove}. */
final class F12Cases implements FeatureCases {
  private static final String REVERSE = "org-reverse-note-order";
  private static final String LOG = "org-log-refile";

  @Override
  public String feature() {
    return "F12";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-move-subtree-down", (step, _, _) -> new MoveSubtree(count(step)),
        "org-move-subtree-up", (step, _, _) -> new MoveSubtree(-count(step)));
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "orgami-oracle-refile", (step, files) -> refile(step, files, step.text(0), titles(step)),
        // The prompt lists the headings of the first level of the file.
        "org-refile",
            (step, files) ->
                refile(
                    step,
                    files,
                    step.file(),
                    List.of(step.input().orElseThrow().replaceFirst(" RET$", ""))));
  }

  @Override
  public Set<String> variables() {
    return Set.of(REVERSE, LOG);
  }

  private static int count(Step step) {
    return step.prefix().map(number -> ((Number) number).intValue()).orElse(1);
  }

  private static List<String> titles(Step step) {
    List<String> titles = new ArrayList<>();
    for (int i = 1; i < step.arguments().size(); i++) {
      titles.add(step.text(i));
    }
    return titles;
  }

  private static List<FileChange> refile(
      Step step, CaseFiles files, String to, List<String> titles) {
    Map<String, Object> variables = files.one().variables();
    RefilePlace place = variables.containsKey(REVERSE) ? RefilePlace.FIRST : RefilePlace.LAST;
    LogMode log =
        Optional.ofNullable(variables.get(LOG))
            .map(value -> LogMode.valueOf(((Symbol) value).name().toUpperCase(Locale.ROOT)))
            .orElse(LogMode.NONE);
    int heading = titles.isEmpty() ? -1 : files.find(to, asWritten(files, to, titles));
    if (to.equals(step.file())) {
      Optional<EntryRef> parent =
          heading < 0
              ? Optional.empty()
              : Optional.of(EntryRef.capture(files.file().document(), heading));
      return List.of(
          FileChange.onEntry(to, files.entry(), new Refile(parent, place, log, step.note())));
    }
    MovedSubtree moved = MovedSubtree.of(files.file(), files.entry());
    return List.of(
        new FileChange(to, heading, new RefileAdd(moved, heading >= 0, place, log, step.note())),
        FileChange.onEntry(step.file(), files.entry(), new RefileRemove(moved)));
  }

  /** Emacs finds a heading also by its title without the cookie (oracle refile-cookies). */
  private static List<String> asWritten(CaseFiles files, String file, List<String> titles) {
    List<String> all =
        FileOutline.of(files.file(file)).entries().stream().map(EntryInfo::title).toList();
    return titles.stream()
        .map(title ->
            all.stream()
                .filter(other -> other.replaceFirst(" \\[[0-9/%]*\\]\r?$", "").equals(title))
                .filter(_ -> !all.contains(title))
                .findFirst()
                .orElse(title))
        .toList();
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new MoveSubtree(random.nextInt(5) - 2),
        (random, file, _) ->
            new Refile(
                random.nextInt(4) == 0
                    ? Optional.empty()
                    : Optional.of(EntryRef.capture(file.document(), any(random, file))),
                place(random),
                log(random),
                F01Cases.anyNote(random)),
        (random, file, _) ->
            new RefileAdd(
                MovedSubtree.of(file, any(random, file)),
                random.nextBoolean(),
                place(random),
                log(random),
                F01Cases.anyNote(random)),
        (random, file, entry) ->
            new RefileRemove(
                MovedSubtree.of(file, random.nextInt(4) == 0 ? any(random, file) : entry)));
  }

  private static int any(Random random, OrgFile file) {
    return random.nextInt(file.document().allEntries().size());
  }

  private static RefilePlace place(Random random) {
    return random.nextBoolean() ? RefilePlace.FIRST : RefilePlace.LAST;
  }

  private static LogMode log(Random random) {
    return LogMode.values()[random.nextInt(LogMode.values().length)];
  }

  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    if (variant != Variant.MIXED && variant != Variant.MIXED_CARRIAGE_RETURNS) {
      return true;
    }
    boolean left = file.equals(OperationCase.INPUT) && !file.equals(destination(one));
    if (failsAtTheEnd(one)) {
      return false; // The entry added at the end is a sibling to pass.
    }
    if (left && leavesNothing(one) || !left && goesToTheEnd(one)) {
      // With the last headline gone, the file has one line, and so one kind of ending: refused.
      // Or the entry comes after the one that the variant adds.
      return false;
    }
    if (variant == Variant.MIXED) {
      return true;
    }
    // Refused: a carriage return does not go to another file (StructureTest), nor is a text with
    // some indented again.
    return !left && !one.settings().contains("adapt_indentation") && !repeatsALine(one, file);
  }

  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    boolean here = destination(one).equals(OperationCase.INPUT);
    return switch (neighbours) {
      // The neighbour is a sibling to pass, or the first headline of the file.
      case BEFORE -> !failsAtTheStart(one) && !(here && goesToTheStart(one));
      // The neighbour is a sibling to pass, or comes before the end. Where nothing is left, the
      // expected text would start with an empty line.
      case AFTER ->
          !failsAtTheEnd(one) && !(here && goesToTheEnd(one)) && (here || !leavesNothing(one));
      // The text of an entry that moves goes with it.
      case INSIDE -> one.unchanged();
    };
  }

  /** The file that the entry goes to. */
  private static String destination(OperationCase one) {
    Step step = one.steps().getFirst();
    return step.command().equals("orgami-oracle-refile") ? step.text(0) : step.file();
  }

  private static boolean toFirstLevel(OperationCase one) {
    Step step = one.steps().getFirst();
    return step.command().equals("orgami-oracle-refile") && step.arguments().size() == 1;
  }

  private static boolean goesToTheStart(OperationCase one) {
    return toFirstLevel(one) && one.variables().containsKey(REVERSE);
  }

  private static boolean goesToTheEnd(OperationCase one) {
    return toFirstLevel(one) && !one.variables().containsKey(REVERSE);
  }

  /** Whether Emacs refuses to go down because of the end of the file. */
  private static boolean failsAtTheEnd(OperationCase one) {
    return one.fails() && one.steps().getFirst().command().equals("org-move-subtree-down");
  }

  private static boolean failsAtTheStart(OperationCase one) {
    return one.fails() && one.steps().getFirst().command().equals("org-move-subtree-up");
  }

  private static boolean leavesNothing(OperationCase one) {
    return !destination(one).equals(OperationCase.INPUT)
        && one.expectedFiles(one.profiles().getFirst())
            .get(OperationCase.INPUT)
            .replace("\uFEFF", "")
            .isEmpty();
  }

  /** The variant takes a new line that is like an old one for that one with another ending. */
  private static boolean repeatsALine(OperationCase one, String file) {
    return !file.equals(OperationCase.INPUT)
        && one.files()
            .get(OperationCase.INPUT)
            .lines()
            .anyMatch(line -> one.files().get(file).lines().toList().contains(line));
  }

  /**
   * Emacs puts the entry between the first one and its children, which change parent. If it is the
   * first one itself, Emacs then deletes the wrong text, and its children are there twice.
   */
  @Override
  public Map<String, Deviation> deviations() {
    return Map.of(
        "refile-top-level-first-steals-children",
        inBoth(
            OperationCase.INPUT,
            """
            * Walk
            Text.
            * A
            ** One
            ** Two
            """),
        "refile-file-top-level-first-steals-children",
        inBoth(
            "target.org",
            """
            * Walk
            Text.
            * A
            ** One
            """),
        "refile-top-level-first-is-first-with-children",
        inBoth(
            OperationCase.INPUT,
            """
            * Walk
            Text.
            ** Child
            * B
            """));
  }

  private static Deviation inBoth(String file, String text) {
    Map<String, String> files = Map.of(file, text);
    return new Deviation(
        Map.of("org-defaults", files, "sample-preferences", files), Optional.empty(), true);
  }
}
