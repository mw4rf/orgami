package orgami.engine.sync;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import orgami.engine.git.GitProcess;
import orgami.engine.git.GitVersion;
import orgami.store.GitMergeIndex;

/**
 * Merges the branch followed into the one checked out, by git's own plumbing: a merge is made as
 * objects first, and the branch then moves to the finished commit by a fast-forward.
 *
 * <p>Only {@link #fastForward} changes working files, the index of the repository or a branch. All
 * the rest makes at most objects that nothing refers to, and the index of orgami's own. No object
 * is ever taken for a side of a conflict that is not a file of that side: git puts its marks in
 * some that it lists as such.
 */
final class Merging {
  private static final String UPSTREAM = "@{upstream}";
  private static final Set<String> FILE_MODES = Set.of("100644", "100755");
  private static final String NEW_FILE = "100644";

  /**
   * Where both branches are.
   *
   * @param head the commit checked out; empty before the first one
   * @param branch the full name of the branch checked out; empty before its first commit
   * @param upstream the commit of the branch followed
   * @param upstreamName its full name
   */
  record Position(Optional<String> head, String branch, String upstream, String upstreamName) {
    String message() {
      return "Merge " + upstreamName.replaceFirst("^refs/(remotes|heads)/", "");
    }
  }

  /**
   * @param theirs how many commits the branch followed has that are not here
   * @param mine how many commits it does not have
   */
  record Distance(int theirs, int mine) {}

  /** A file of a tree, or one version of a file in conflict. */
  record Entry(String mode, String id) {}

  /** The versions that git lists for a path in conflict, by their number: 1 is the ancestor. */
  record Conflict(String path, Map<Integer, Entry> stages) {}

  /**
   * @param tree the merged one; with marks in it if there is a conflict
   */
  record Rehearsal(String tree, List<Conflict> conflicts) {}

  private final GitCalls git;
  private final WorkspaceFiles files;

  /** Where a merged tree is made. */
  private final GitMergeIndex made;

  /** Has the tree that the files are becoming, as long as they are. */
  private final GitMergeIndex target;

  Merging(GitCalls git, WorkspaceFiles files, Path gitDirectory) {
    this.git = git;
    this.files = files;
    this.made = GitMergeIndex.forMaking(gitDirectory);
    this.target = GitMergeIndex.forTarget(gitDirectory);
  }

  // Looking

  Position position() throws GitFailure {
    GitProcess.Answer answer =
        git.ask("rev-parse", "HEAD", UPSTREAM, "--symbolic-full-name", "HEAD", UPSTREAM);
    if (answer.exitCode() == 0) {
      List<String> lines = lines(answer, 4);
      return new Position(Optional.of(lines.get(0)), lines.get(2), lines.get(1), lines.get(3));
    }
    boolean unborn = git.ask("rev-parse", "--verify", "--quiet", "HEAD").exitCode() != 0;
    GitProcess.Answer followed = git.ask("rev-parse", UPSTREAM, "--symbolic-full-name", UPSTREAM);
    if (!unborn || followed.exitCode() != 0) {
      // It is set, or the run would have ended earlier: the remote has no such branch.
      throw new GitFailure(SyncFailure.NO_UPSTREAM);
    }
    List<String> lines = lines(followed, 2);
    return new Position(Optional.empty(), "", lines.get(0), lines.get(1));
  }

  Distance distance(Position at) throws GitFailure {
    try {
      if (at.head().isEmpty()) {
        return new Distance(Integer.parseInt(git.line("rev-list", "--count", at.upstream())), 0);
      }
      String[] counts =
          git.line("rev-list", "--count", "--left-right", at.head().get() + "..." + at.upstream())
              .split("\t");
      if (counts.length == 2) {
        return new Distance(Integer.parseInt(counts[1]), Integer.parseInt(counts[0]));
      }
    } catch (NumberFormatException e) {
      // Told below.
    }
    throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
  }

  String treeOf(String commit) throws GitFailure {
    return git.line("rev-parse", "--verify", commit + "^{tree}");
  }

  /** The files that differ between what is checked out and a tree, sorted. */
  Set<String> changes(Position at, String tree) throws GitFailure {
    return new TreeSet<>(
        (at.head().isPresent()
                ? git.local(
                    "diff-tree", "-r", "-z", "--name-only", "--no-renames", at.head().get(), tree)
                : git.local("ls-tree", "-r", "-z", "--name-only", tree))
            .fields());
  }

  // Rehearsing

  /** Merges two commits that have both gone on. Changes no file, no index and no branch. */
  Rehearsal rehearse(Position at) throws GitFailure {
    boolean able =
        GitVersion.parse(git.local("version").output())
            .orElseThrow(() -> new GitFailure(SyncFailure.UNREADABLE_ANSWER))
            .rehearsesMerges();
    if (!able) {
      throw new GitFailure(SyncFailure.OLD_GIT);
    }
    GitProcess.Answer answer =
        git.ask(
            "merge-tree",
            "--write-tree",
            "-z",
            "--no-messages",
            at.head().orElseThrow(),
            at.upstream());
    if (answer.exitCode() > 1 || answer.exitCode() < 0) {
      throw GitMessages.failure(answer);
    }
    List<String> fields = answer.fields();
    if (fields.isEmpty() || !isId(fields.getFirst())) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    Map<String, Map<Integer, Entry>> conflicts = new LinkedHashMap<>();
    for (String field : fields.subList(1, fields.size())) {
      // "<mode> <identifier> <number>\t<path>"
      String[] parts = field.split("\t", 2);
      String[] words = parts[0].split(" ");
      if (parts.length != 2 || words.length != 3 || !words[2].matches("[123]")) {
        throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
      }
      conflicts
          .computeIfAbsent(parts[1], _ -> new TreeMap<>())
          .put(Integer.valueOf(words[2]), new Entry(words[0], words[1]));
    }
    // Both say whether the tree has marks in it.
    if ((answer.exitCode() == 0) != conflicts.isEmpty()) {
      throw new GitFailure(
          answer.exitCode() == 0 ? SyncFailure.UNREADABLE_ANSWER : SyncFailure.MERGE_BY_HAND);
    }
    return new Rehearsal(
        fields.getFirst(),
        conflicts.entrySet().stream()
            .map(conflict -> new Conflict(conflict.getKey(), conflict.getValue()))
            .toList());
  }

  /** Both versions of a file in conflict, each empty if that side does not have it. */
  private record Pair(Optional<Entry> mine, Optional<Entry> theirs) {}

  private Map<String, Pair> pairs(Position at, List<Conflict> conflicts) throws GitFailure {
    Map<String, Entry> mine = entries(at.head().orElseThrow());
    Map<String, Entry> theirs = entries(at.upstream());
    Map<String, Pair> pairs = new LinkedHashMap<>();
    for (Conflict conflict : conflicts) {
      pairs.put(conflict.path(), new Pair(side(conflict, 2, mine), side(conflict, 3, theirs)));
    }
    return pairs;
  }

  /**
   * The version of a side, once it is sure that it is a file of that side: under the same name, or
   * under another one if the side has none of this name. When names cross, git lists a content that
   * it has merged itself, with its marks.
   */
  private static Optional<Entry> side(Conflict conflict, int number, Map<String, Entry> tree)
      throws GitFailure {
    Entry listed = conflict.stages().get(number);
    Entry there = tree.get(conflict.path());
    if (listed == null && there == null) {
      return Optional.empty();
    }
    boolean own =
        listed != null
            && FILE_MODES.contains(listed.mode())
            && (there != null
                ? there.id().equals(listed.id())
                : tree.values().stream().anyMatch(entry -> entry.id().equals(listed.id())));
    if (!own) {
      throw new GitFailure(SyncFailure.MERGE_BY_HAND);
    }
    return Optional.of(listed);
  }

  NeedsChoice choice(Position at, List<Conflict> conflicts) throws GitFailure {
    Map<String, Pair> pairs = pairs(at, conflicts);
    String head = at.head().orElseThrow();
    List<String> bases =
        git.local("rev-parse", head + "..." + at.upstream())
            .output()
            .lines()
            .filter(line -> line.startsWith("^"))
            .map(line -> line.substring(1))
            .toList();
    Map<String, Entry> before = bases.isEmpty() ? Map.of() : entries(bases.getFirst());
    Set<String> known = new HashSet<>();
    before.values().forEach(entry -> known.add(entry.id()));
    List<ConflictedFile> all = new ArrayList<>();
    for (Conflict conflict : conflicts) {
      Pair pair = pairs.get(conflict.path());
      // Of several ancestors git makes one, and may put marks in it.
      Optional<Entry> ancestor =
          Optional.ofNullable(conflict.stages().get(1))
              .filter(entry -> known.contains(entry.id()))
              .or(() -> Optional.ofNullable(before.get(conflict.path())))
              .filter(entry -> FILE_MODES.contains(entry.mode()));
      all.add(
          new ConflictedFile(
              conflict.path(),
              files.name(conflict.path()),
              files.inWorkspace(conflict.path()).isPresent(),
              version(ancestor),
              version(pair.mine()),
              version(pair.theirs())));
    }
    return new NeedsChoice(
        new NeedsChoice.Sides(head, at.upstream(), bases.stream().findFirst()), all);
  }

  private Optional<ConflictedFile.Version> version(Optional<Entry> entry) throws GitFailure {
    return entry.isEmpty()
        ? Optional.empty()
        : Optional.of(ConflictedFile.Version.of(git.read(entry.get().id())));
  }

  // Resolving

  /**
   * Makes the tree of a rehearsal with each file in conflict replaced, on the index of orgami's
   * own. Changes no file, no other index and no branch.
   *
   * @param resolutions one for each conflict and no other, by the path
   */
  String resolve(Position at, Rehearsal rehearsal, Map<String, FileResolution> resolutions)
      throws GitFailure {
    Map<String, Pair> pairs = pairs(at, rehearsal.conflicts());
    Map<String, Entry> wanted = entries(rehearsal.tree());
    String none = "0".repeat(rehearsal.tree().length());
    List<String> lines = new ArrayList<>();
    for (Conflict conflict : rehearsal.conflicts()) {
      String path = conflict.path();
      Optional<Entry> entry = entry(pairs.get(path), resolutions.get(path));
      if (entry.isPresent()) {
        wanted.put(path, entry.get());
        lines.add(entry.get().mode() + " " + entry.get().id() + "\t" + path);
      } else {
        wanted.remove(path);
        lines.add("0 " + none + "\t" + path);
      }
    }
    GitCalls own = git.on(made.file());
    String tree;
    made.remove();
    try {
      own.local("read-tree", rehearsal.tree());
      GitCalls.succeeded(own.ask(List.of("update-index", "-z", "--index-info"), lines));
      tree = own.line("write-tree");
    } finally {
      made.remove();
    }
    // No file of the rehearsal in conflict is left, and no other one is changed.
    if (!entries(tree).equals(wanted)) {
      throw new GitFailure(SyncFailure.MERGE_BY_HAND);
    }
    return tree;
  }

  private Optional<Entry> entry(Pair pair, FileResolution resolution) throws GitFailure {
    String mode = pair.mine().or(pair::theirs).map(Entry::mode).orElse(NEW_FILE);
    return switch (resolution) {
      case FileResolution.TakeMine _ -> pair.mine();
      case FileResolution.TakeTheirs _ -> pair.theirs().map(entry -> new Entry(mode, entry.id()));
      case FileResolution.Deletion _ -> Optional.empty();
      case FileResolution.Merged(byte[] bytes) -> Optional.of(new Entry(mode, git.store(bytes)));
    };
  }

  /** Makes the commit that joins both sides, without moving a branch to it. */
  String commit(Position at, String tree) throws GitFailure {
    return git.line(
        "commit-tree",
        tree,
        "-p",
        at.head().orElseThrow(),
        "-p",
        at.upstream(),
        "-m",
        at.message());
  }

  // Moving

  /** Notes which tree the files are about to become. The note stays until {@link #forget}. */
  void announce(String tree) throws GitFailure {
    target.remove();
    try {
      git.on(target.file()).local("read-tree", tree);
    } catch (GitFailure e) {
      target.remove();
      throw e;
    }
  }

  /**
   * Moves the branch, the index and the files to a commit that descends from the head. Git looks at
   * every file first and refuses the whole if one is in the way.
   */
  GitProcess.Answer fastForward(String commit) throws GitFailure {
    return git.ask(
        "merge",
        "--ff-only",
        "--no-autostash",
        "--no-squash",
        "--no-overwrite-ignore",
        "--no-stat",
        commit);
  }

  void forget() {
    target.remove();
  }

  /**
   * After a merge that was cut short: which of the changed files are neither as they were nor as
   * the merge was to make them, and may be there in part. Without a tree to compare with, all.
   *
   * @param changed files that are not as in the head
   */
  Set<String> cutShort(Optional<String> head, Set<String> changed) throws GitFailure {
    if (!target.exists() || changed.isEmpty()) {
      return Set.of();
    }
    GitCalls own = git.on(target.file());
    GitProcess.Answer tree = own.ask("write-tree");
    if (tree.exitCode() != 0) {
      return changed;
    }
    Set<String> suspect =
        new TreeSet<>(changes(new Position(head, "", "", ""), tree.output().strip()));
    suspect.retainAll(changed);
    if (!suspect.isEmpty()) {
      suspect.retainAll(
          own.local(
                  "--no-optional-locks",
                  "diff",
                  "--name-only",
                  "-z",
                  "--no-renames",
                  "--no-ext-diff",
                  "--ignore-submodules=all")
              .fields());
    }
    return suspect;
  }

  /** What a commit or a tree has, by path. */
  private Map<String, Entry> entries(String tree) throws GitFailure {
    Map<String, Entry> entries = new LinkedHashMap<>();
    for (String field : git.local("ls-tree", "-r", "-z", tree).fields()) {
      // "<mode> <type> <identifier>\t<path>"
      String[] parts = field.split("\t", 2);
      String[] words = parts[0].split(" ");
      if (parts.length != 2 || words.length != 3) {
        throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
      }
      entries.put(parts[1], new Entry(words[0], words[2]));
    }
    return entries;
  }

  private static boolean isId(String word) {
    return word.matches("[0-9a-f]{40,64}");
  }

  private static List<String> lines(GitProcess.Answer answer, int count) throws GitFailure {
    List<String> lines = answer.output().lines().toList();
    if (lines.size() != count) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    return lines;
  }
}
