package orgami.engine.preferences;

import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.index.WrittenPath;
import orgami.engine.phrase.NamePhrase;
import orgami.engine.phrase.Phrase;
import orgami.store.PortableName;

/** Looks at the names of files that the preferences give, see {@link PortableName}. */
final class WrittenNames {
  private WrittenNames() {}

  /** What is wrong with the names of the files, and of their folders, that a pattern makes. */
  static Optional<Phrase> ofPattern(String pattern) {
    // A number has two digits or more, and a slug is made so that no name is reserved.
    String made = Placeholders.fill(pattern, word -> word.equals("slug") ? "slug" : "00");
    return Stream.of(slashes(made).replaceFirst("^[A-Za-z]:/", "").split("/"))
        .filter(name -> !name.equals(".") && !name.equals(".."))
        .flatMap(name -> PortableName.problem(name).stream())
        .findFirst()
        .map(NamePhrase::of);
  }

  /** What is wrong with the name of the file at a path. Its folders are there already. */
  static Optional<Phrase> ofFile(String path) {
    String written = slashes(path);
    return PortableName.problem(written.substring(written.lastIndexOf('/') + 1))
        .map(NamePhrase::of);
  }

  /** The same for the file of an archive location, if it names one. */
  static Optional<Phrase> ofArchive(String location) {
    int end = location.indexOf("::");
    // As the location is read: %s is the name of a file, which may be anything.
    return end <= 0
        ? Optional.empty()
        : ofFile(location.substring(0, end).replace("%s", "x").replace("%%", "%"));
  }

  private static String slashes(String path) {
    return WrittenPath.read(path, Path.of(""));
  }
}
