package orgami.app.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.theme.ColorPalette;
import orgami.app.theme.Theme;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/** The folder of the user's palettes, and the one that the preferences name. For one thread. */
final class PaletteFolder {
  static final String NAME = "themes";

  private static final String END = ".css";

  /** Far more than a palette needs. */
  private static final long MOST_BYTES = 1 << 20;

  /** What is found of the palette that is wanted. */
  private sealed interface Content {}

  /** None is wanted, or one that is built in. */
  private record NotNeeded() implements Content {}

  private record Missing() implements Content {}

  private record Unreadable() implements Content {}

  private record Read(String css) implements Content {}

  /** What the folder has at one moment. */
  record Seen(List<String> names, String wanted, Content content) {}

  private final Path folder;
  private Seen seen = new Seen(List.of(), "", new NotNeeded());
  private Palettes known = Palettes.NONE;
  private Optional<Phrase> problem = Optional.empty();

  PaletteFolder(Path folder) {
    this.folder = folder;
  }

  /** What was made of the folder when it was last read. */
  Palettes known() {
    return known;
  }

  String wanted() {
    return seen.wanted();
  }

  /** Why the palette that is wanted does not apply. */
  Optional<Phrase> problem() {
    return problem;
  }

  /** Returns what the folder has now for the same palette, without taking note of it. */
  Seen look() {
    return look(seen.wanted());
  }

  boolean isOther(Seen now) {
    return !now.equals(seen);
  }

  /** Reads the folder for a palette. */
  void read(String wanted) {
    Seen now = look(wanted);
    if (!isOther(now)) {
      return;
    }
    seen = now;
    String file = NAME + "/" + wanted + END;
    Optional<String> sheet = Optional.empty();
    problem = Optional.empty();
    switch (now.content()) {
      case NotNeeded _ -> {}
      case Missing _ ->
          problem = Optional.of(Phrase.of(Kind.NO_PALETTE, Phrase.quoted(wanted), file));
      case Unreadable _ -> problem = Optional.of(Phrase.of(Kind.PALETTE_UNREADABLE, file));
      case Read(String css) -> {
        ColorPalette palette = ColorPalette.read(css);
        problem =
            palette
                .lack()
                .map(lack ->
                    Phrase.of(
                        lack.dark() ? Kind.PALETTE_LACKS_DARK : Kind.PALETTE_LACKS_LIGHT,
                        file,
                        lack.token()));
        sheet = problem.isEmpty() ? Optional.of(palette.sheet()) : Optional.empty();
      }
    }
    known = new Palettes(now.names(), wanted, sheet, Optional.empty());
  }

  private Seen look(String wanted) {
    return new Seen(names(), wanted, content(wanted));
  }

  /** A folder that cannot be read has none. */
  private List<String> names() {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(folder)) {
      return files
          .filter(Files::isRegularFile)
          .map(file -> file.getFileName().toString())
          .filter(name -> name.endsWith(END) && !name.startsWith("."))
          .map(name -> name.substring(0, name.length() - END.length()))
          .filter(name -> !Theme.palettes().contains(name))
          .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(String::compareTo))
          .toList();
    } catch (IOException | UncheckedIOException e) {
      return List.of();
    }
  }

  private Content content(String wanted) {
    if (wanted.isEmpty() || Theme.palettes().contains(wanted)) {
      return new NotNeeded();
    }
    try {
      Path file = folder.resolve(wanted + END).normalize();
      // A name is no path: it does not lead out of the folder.
      if (!folder.normalize().equals(file.getParent()) || !Files.exists(file)) {
        return new Missing();
      }
      if (!Files.isRegularFile(file) || Files.size(file) > MOST_BYTES) {
        return new Unreadable();
      }
      return new Read(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    } catch (InvalidPathException e) {
      return new Missing();
    } catch (IOException e) {
      return new Unreadable();
    }
  }
}
