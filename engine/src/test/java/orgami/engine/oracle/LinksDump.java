package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * Where the links of a workspace lead in Emacs: a dump {@code *.links} of {@code
 * oracle/cases/links}, in the format of {@code oracle/README.md}.
 *
 * @param name name of the workspace
 * @param files its files, relative to it
 */
public record LinksDump(String name, List<String> files, List<Followed> links) {
  /** The home directory of Emacs, for the paths of the engine. Nothing is read there. */
  public static final Path HOME = Path.of("/home/oracle").toAbsolutePath();

  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.oracle.directory")))
          .resolve("cases/links");
  private static final String EXTENSION = ".links";
  private static final String DEMO = "demo";
  private static final Pattern LINK =
      Pattern.compile("link: (\\S+) (\\d+:\\d+) (\\w+) (\\S+)(?: (.*))?");

  /**
   * A link that Emacs opened.
   *
   * @param file the file that has it
   * @param place its line and column, from 1, such as {@code 3:14}
   * @param form {@code bracket}, {@code angle} or {@code plain}
   * @param type the type that Emacs gives it
   * @param path what it leads to; nothing for the demo workspace
   * @param asks whether Emacs proposed to create a heading, which was declined
   * @param outcome the last line: {@code opens: …}, {@code fails: …}, {@code system: yes} or {@code
   *     external: yes}
   */
  public record Followed(
      String file,
      String place,
      String form,
      String type,
      String path,
      boolean asks,
      String outcome) {
    /** Returns the words that name the link in a test. */
    public String key() {
      return (file + " " + place + " " + type + " " + path).strip();
    }
  }

  public static List<LinksDump> all() {
    try (Stream<Path> files = Files.list(DIRECTORY)) {
      return files
          .map(file -> file.getFileName().toString())
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .map(file -> read(file.substring(0, file.length() - EXTENSION.length())))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static LinksDump demo() {
    return read(DEMO);
  }

  public static LinksDump read(String name) {
    List<List<String>> blocks =
        Arrays.stream(text(DIRECTORY.resolve(name + EXTENSION)).split("\n\n"))
            .map(block -> List.of(block.split("\n")))
            .toList();
    List<String> files =
        blocks.getFirst().stream()
            .filter(line -> line.startsWith("file: "))
            .map(line -> line.substring("file: ".length()))
            .toList();
    return new LinksDump(
        name, files, blocks.stream().skip(1).map(block -> followed(name, block)).toList());
  }

  private static Followed followed(String name, List<String> block) {
    Matcher link = LINK.matcher(block.getFirst());
    boolean asks = block.size() == 3 && block.get(1).equals("asks: create");
    if (!link.matches() || block.size() != (asks ? 3 : 2)) {
      throw new IllegalStateException(name + ": unknown lines at " + block.getFirst());
    }
    return new Followed(
        link.group(1),
        link.group(2),
        link.group(3),
        link.group(4),
        Optional.ofNullable(link.group(5)).orElse(""),
        asks,
        block.getLast());
  }

  /** Returns the directory of the workspace, where the harness puts it for Emacs. */
  public Path root() {
    return HOME.resolve("links").resolve(name);
  }

  /** Returns the workspace as the engine reads it. */
  public WorkspaceIndex index() {
    boolean demo = name.equals(DEMO);
    Path fixtures = DIRECTORY.resolve("../../../fixtures/demo").normalize();
    Path sources = demo ? fixtures : DIRECTORY.resolve(name);
    SettingsReader settings =
        new SettingsReader(
            new PreferencesReader()
                .read(demo ? text(fixtures.resolve("preferences.toml")) : "")
                .preferences());
    List<FileIndex> all = new ArrayList<>();
    for (String file : files) {
      all.add(
          FileIndex.of(
              settings.read(root().resolve(file), SourceText.of(text(sources.resolve(file))))));
    }
    return WorkspaceIndex.of(all);
  }

  private static String text(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return name;
  }
}
