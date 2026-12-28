package orgami.oracle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import orgami.oracle.LispReader.Symbol;

/** One case directory, as described in {@code oracle/README.md}. */
record OracleCase(Path directory) {
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]", Locale.ROOT);

  String name() {
    return directory.getFileName().toString();
  }

  /** The text given to Emacs. */
  String input() throws IOException {
    return Files.readString(directory.resolve("input.org"));
  }

  /** The text Emacs produced under {@code profile}. */
  String expected(String profile) throws IOException {
    Path own = directory.resolve("expected." + profile + ".org");
    return Files.readString(Files.exists(own) ? own : directory.resolve("expected.org"));
  }

  LocalDateTime time() throws IOException {
    return LocalDateTime.parse((String) property(":time"), TIME);
  }

  /** Title of the headline the command is called on; empty for the start of the file. */
  Optional<String> target() throws IOException {
    return property(":target") instanceof String title ? Optional.of(title) : Optional.empty();
  }

  String command() throws IOException {
    return ((Symbol) property(":command")).name();
  }

  List<?> arguments() throws IOException {
    return (List<?>) property(":arguments");
  }

  List<String> profiles() throws IOException {
    return ((List<?>) property(":profiles")).stream().map(p -> ((Symbol) p).name()).toList();
  }

  private Object property(String key) throws IOException {
    List<?> form = (List<?>) LispReader.read(Files.readString(directory.resolve("case.el")));
    int index = form.indexOf(new Symbol(key));
    if (index < 0) {
      throw new IllegalStateException(name() + ": no " + key);
    }
    return form.get(index + 1);
  }

  @Override
  public String toString() {
    return name();
  }
}
