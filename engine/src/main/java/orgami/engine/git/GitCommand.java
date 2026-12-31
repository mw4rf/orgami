package orgami.engine.git;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The closed list of what orgami may ask of git (plan/SAFETY.md §7). {@link GitProcess} starts
 * nothing else, wherever the arguments come from: a command that throws work away or rewrites
 * history has no name here, and the options that would make one of these do so are refused.
 */
public enum GitCommand {
  // Reading.
  STATUS("status"),
  LOG("log"),
  REV_PARSE("rev-parse"),
  REV_LIST("rev-list"),
  CAT_FILE("cat-file"),
  LS_TREE("ls-tree"),
  LS_REMOTE("ls-remote"),
  DIFF("diff"),
  DIFF_TREE("diff-tree"),
  BLAME("blame"),
  /** Only to read a setting. */
  CONFIG("config"),
  /** Only to list the names. */
  REMOTE("remote"),
  MERGE_TREE("merge-tree"),
  VERSION("version"),

  // Making objects, the last four on an index of orgami's own.
  HASH_OBJECT("hash-object"),
  READ_TREE("read-tree"),
  UPDATE_INDEX("update-index"),
  WRITE_TREE("write-tree"),
  COMMIT_TREE("commit-tree"),

  // Changing the repository, forward only.
  INIT("init"),
  ADD("add"),
  COMMIT("commit"),
  FETCH("fetch"),
  /**
   * Only with {@code --ff-only}, to one commit: a branch moves to a tree that is known already, or
   * git refuses the whole.
   */
  MERGE("merge"),
  PUSH("push");

  private static final Set<GitCommand> CHANGING = Set.of(INIT, ADD, COMMIT, FETCH, MERGE, PUSH);

  /**
   * The commands that read or write an index. They run only on an index of orgami's own ({@link
   * GitProcess#withIndex}): on the index of the repository they would replace what the user has
   * staged.
   */
  private static final Set<GitCommand> ON_OWN_INDEX = Set.of(READ_TREE, UPDATE_INDEX, WRITE_TREE);

  /**
   * All that {@code merge} may be given beside the commit. But for the first, each turns off
   * something that the settings of the user could turn on, and that would set changes aside, leave
   * the branch where it is, or write over a file that git ignores.
   */
  private static final Set<String> MERGE_OPTIONS =
      Set.of("--ff-only", "--no-autostash", "--no-squash", "--no-overwrite-ignore", "--no-stat");

  /** With them {@code read-tree} writes working files, or merges into what is checked out. */
  private static final Set<String> READ_TREE_REFUSED = Set.of("-u", "--reset", "-m");

  /** Before the name of the command. Others could name another repository. */
  private static final Set<String> GLOBAL_OPTIONS =
      Set.of("--no-optional-locks", "--literal-pathspecs");

  /**
   * The settings that {@code -c} may give, whole, with their values. Each one turns off something
   * that the settings of the user could turn on: a program to start, another form of an answer. Any
   * other could name a program for git to start ({@code core.sshCommand}, {@code alias.*}, {@code
   * core.pager}).
   */
  private static final Set<String> SETTINGS =
      Set.of(
          "core.fsmonitor=false",
          "log.showSignature=false",
          "log.follow=false",
          "trailer.separators=:",
          "blame.ignoreRevsFile=");

  /** The options that throw work away or rewrite history. */
  private static final Set<String> REFUSED = Set.of("--amend", "--hard", "-D", "--mirror", "-f");

  private final String word;

  GitCommand(String word) {
    this.word = word;
  }

  /** The name that git knows it by. */
  public String word() {
    return word;
  }

  /** Whether the command may run only on an index of orgami's own, never on the repository's. */
  public boolean needsOwnIndex() {
    return ON_OWN_INDEX.contains(this);
  }

  /**
   * Finds the command in the arguments of git, and looks at its options.
   *
   * <p>The options of a command that only reads are free: a text to look for may have any form.
   *
   * @throws IllegalArgumentException if git must not be given these arguments. This is an error of
   *     the program. The message holds none of them
   */
  static GitCommand of(List<String> arguments) {
    int at = 0;
    while (at < arguments.size() && arguments.get(at).startsWith("-")) {
      if (arguments.get(at).equals("-c")) {
        if (at + 1 >= arguments.size() || !SETTINGS.contains(arguments.get(at + 1))) {
          throw new IllegalArgumentException("not a setting of git for orgami");
        }
        at += 2;
      } else if (GLOBAL_OPTIONS.contains(arguments.get(at))) {
        at++;
      } else {
        throw new IllegalArgumentException("not an option of git for orgami");
      }
    }
    if (at >= arguments.size()) {
      throw new IllegalArgumentException("no command of git");
    }
    String name = arguments.get(at);
    Optional<GitCommand> command =
        Arrays.stream(values()).filter(one -> one.word.equals(name)).findFirst();
    if (command.isEmpty() || !command.get().allows(arguments.subList(at + 1, arguments.size()))) {
      throw new IllegalArgumentException("not a command of git for orgami");
    }
    return command.get();
  }

  private boolean allows(List<String> rest) {
    boolean form =
        switch (this) {
          case CONFIG -> rest.stream().anyMatch(word -> word.matches("--get(-all|-regexp)?"));
          case REMOTE -> rest.isEmpty();
          case READ_TREE -> rest.stream().noneMatch(READ_TREE_REFUSED::contains);
          case MERGE -> isFastForward(rest);
          // "+main" forces, ":main" deletes.
          case PUSH ->
              rest.stream()
                  .noneMatch(word ->
                      word.startsWith("+")
                          || word.startsWith(":")
                          || Set.of("--delete", "-d", "--prune").contains(word));
          default -> true;
        };
    return form && (!CHANGING.contains(this) || !hasRefusedOption(rest));
  }

  private static boolean isFastForward(List<String> rest) {
    List<String> others = rest.stream().filter(word -> !MERGE_OPTIONS.contains(word)).toList();
    return rest.contains("--ff-only") && others.size() == 1 && !others.getFirst().startsWith("-");
  }

  private static boolean hasRefusedOption(List<String> rest) {
    for (int i = 0; i < rest.size() && !rest.get(i).equals("--"); i++) {
      if (rest.get(i).equals("-m")) {
        // The message has any form.
        i++;
      } else if (REFUSED.contains(rest.get(i)) || rest.get(i).startsWith("--force")) {
        return true;
      }
    }
    return false;
  }
}
