package orgami.oracle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.oracle.LispReader.Symbol;

/**
 * One reading of an Org file by Emacs in the agenda family, and the dump it leaves: a run declared
 * in {@code oracle/cases/agenda/runs.el}, or the entries of a source under {@code org-defaults}.
 *
 * @param source path below {@code oracle/cases/agenda}, or below the repository when it starts with
 *     {@code fixtures/}; separated by {@code /}
 * @param name what distinguishes this run from the others of the same source, possibly nothing
 * @param profile name of the preferences
 * @param settings TOML text laid over the profile, possibly empty; keys of plan/CONFIG.md
 * @param kind what is dumped
 */
public record AgendaRun(String source, String name, String profile, String settings, Kind kind) {

  private static final String FIXTURES = "fixtures/";

  /** What a run dumps. */
  public enum Kind {
    /** An {@link EntriesDump}. */
    ENTRIES(".entries"),
    /** An {@link AgendaDump}. */
    AGENDA(".agenda"),
    /** The habits with their graphs, which the tests of {@code engine} read. */
    HABITS(".habits"),
    /** The diary expressions in the calendar export of Org, which the tests of engine read. */
    ICAL(".ical");

    private final String extension;

    Kind(String extension) {
      this.extension = extension;
    }
  }

  /** Returns every run, whether or not its dump exists. */
  public static List<AgendaRun> all() throws IOException {
    List<AgendaRun> runs = new ArrayList<>();
    for (Object form :
        (List<?>) LispReader.read(Files.readString(directory().resolve("runs.el")))) {
      List<?> run = (List<?>) form;
      runs.add(
          new AgendaRun(
              (String) property(run, ":source").orElseThrow(),
              (String) property(run, ":name").orElse(""),
              ((Symbol) property(run, ":profile").orElseThrow()).name(),
              (String) property(run, ":settings").orElse(""),
              property(run, ":habits").isPresent()
                  ? Kind.HABITS
                  : property(run, ":ical").isPresent()
                      ? Kind.ICAL
                      : property(run, ":now").isPresent() ? Kind.AGENDA : Kind.ENTRIES));
    }
    Set<String> declared = new HashSet<>(runs.stream().map(AgendaRun::dumpName).toList());
    for (String source : sources()) {
      AgendaRun entries = new AgendaRun(source, "", "org-defaults", "", Kind.ENTRIES);
      if (!declared.contains(entries.dumpName())) {
        runs.add(entries);
      }
    }
    return runs;
  }

  /** Returns the runs that dump the entries. */
  public static List<AgendaRun> entriesRuns() throws IOException {
    return all().stream().filter(run -> run.kind() == Kind.ENTRIES).toList();
  }

  /** Returns the runs that dump the agenda. */
  public static List<AgendaRun> agendaRuns() throws IOException {
    return all().stream().filter(run -> run.kind() == Kind.AGENDA).toList();
  }

  /** Returns the names of the dumps that exist, whether or not a run gives them. */
  static List<String> dumped() throws IOException {
    List<String> dumps = new ArrayList<>();
    for (Kind kind : Kind.values()) {
      dumps.addAll(files(directory(), kind.extension));
    }
    return dumps;
  }

  /** Returns the path of the Org file. */
  public Path file() {
    return (source.startsWith(FIXTURES) ? repository() : directory()).resolve(source);
  }

  /** Returns the path of the dump, below {@code oracle/cases/agenda}. */
  String dumpName() {
    return source + (name.isEmpty() ? "" : "." + name) + kind.extension;
  }

  /** Returns the committed dump of the entries. */
  public EntriesDump entriesDump() throws IOException {
    return EntriesDump.parse(Files.readString(directory().resolve(dumpName())));
  }

  /** Returns the committed dump of the agenda. */
  public AgendaDump agendaDump() throws IOException {
    return AgendaDump.parse(Files.readString(directory().resolve(dumpName())));
  }

  @Override
  public String toString() {
    return dumpName();
  }

  private static List<String> sources() throws IOException {
    return Stream.concat(
            files(repository().resolve(FIXTURES), ".org").stream().map(FIXTURES::concat),
            files(directory(), ".org").stream())
        .toList();
  }

  private static Optional<Object> property(List<?> form, String key) {
    int index = form.indexOf(new Symbol(key));
    return index < 0 ? Optional.empty() : Optional.of(form.get(index + 1));
  }

  private static Path directory() {
    return OracleFiles.directory().resolve(OracleFiles.AGENDA);
  }

  private static Path repository() {
    return OracleFiles.directory().getParent();
  }

  private static List<String> files(Path root, String extension) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(Files::isRegularFile)
          .map(file -> root.relativize(file).toString().replace('\\', '/'))
          .filter(name -> name.endsWith(extension))
          .sorted()
          .toList();
    }
  }
}
