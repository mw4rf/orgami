package orgami.engine.calendars;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.ApplicationFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The copies of the subscriptions, in the directory {@code calendars} of the application: {@code
 * <key>.ics}, the bytes as received, and {@code <key>.toml}, what was said of them (plan/SAFETY.md
 * §10). Losing one loses nothing that is not fetched again.
 *
 * <p>For one thread at a time.
 */
final class CalendarCopies {
  /**
   * What is known of the bytes of a calendar.
   *
   * @param entityTag as the server wrote it
   * @param lastModified the same
   * @param lastSuccess when the server last said that these are its bytes
   */
  record About(Optional<String> entityTag, Optional<String> lastModified, Instant lastSuccess) {
    About at(Instant now) {
      return new About(entityTag, lastModified, now);
    }

    @Override
    public String toString() {
      return "About[lastSuccess=" + lastSuccess + "]";
    }
  }

  /** A calendar and what is known of it. */
  record Copy(byte[] bytes, About about) {
    @Override
    public String toString() {
      return "Copy[bytes=" + bytes.length + "]";
    }
  }

  private static final Log LOG = Log.of(CalendarCopies.class);
  private static final String DIRECTORY = "calendars";
  private static final Pattern FILE = Pattern.compile("([0-9a-f]{12})\\.(?:ics|toml)");
  private static final PreferencePath ENTITY_TAG = PreferencePath.of("answer", "entity_tag");
  private static final PreferencePath LAST_MODIFIED = PreferencePath.of("answer", "last_modified");
  private static final PreferencePath LAST_SUCCESS = PreferencePath.of("answer", "last_success");

  private final Path directory;

  /**
   * @param dataDirectory that of the application, an absolute path
   */
  CalendarCopies(Path dataDirectory) {
    if (!dataDirectory.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path");
    }
    this.directory = dataDirectory.resolve(DIRECTORY);
  }

  private ApplicationFile calendar(Address address) {
    return new ApplicationFile(directory.resolve(address.key() + ".ics"));
  }

  private ApplicationFile about(Address address) {
    return new ApplicationFile(directory.resolve(address.key() + ".toml"));
  }

  /**
   * Returns the copy of a calendar, if there is one.
   *
   * @throws IOException if there is something that is not a whole copy
   */
  Optional<Copy> read(Address address) throws IOException {
    Optional<byte[]> bytes = calendar(address).read();
    Optional<byte[]> about = about(address).read();
    if (bytes.isEmpty() && about.isEmpty()) {
      return Optional.empty();
    }
    Optional<About> known = about.flatMap(CalendarCopies::parse);
    if (bytes.isEmpty() || known.isEmpty()) {
      throw new IOException("not a whole copy");
    }
    return Optional.of(new Copy(bytes.get(), known.get()));
  }

  private static Optional<About> parse(byte[] text) {
    return StateDocument.parse(new String(text, StandardCharsets.UTF_8))
        .flatMap(document ->
            text(document, LAST_SUCCESS)
                .flatMap(CalendarCopies::instant)
                .map(success ->
                    new About(text(document, ENTITY_TAG), text(document, LAST_MODIFIED), success)));
  }

  private static Optional<String> text(StateDocument document, PreferencePath path) {
    return document.value(path).filter(String.class::isInstance).map(String.class::cast);
  }

  private static Optional<Instant> instant(String written) {
    try {
      return Optional.of(Instant.parse(written));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Writes the copy of a calendar. The bytes come first: if the program stops before the rest, what
   * is said of them is older than they are, and they are fetched again. The other way round, old
   * bytes would pass for new ones.
   *
   * @param bytes nothing if those that are there still hold
   */
  void write(Address address, Optional<byte[]> bytes, About about) throws IOException {
    if (bytes.isPresent()) {
      replace(calendar(address), bytes.get());
    }
    StateDocument document = StateDocument.EMPTY.with(LAST_SUCCESS, about.lastSuccess().toString());
    if (about.entityTag().isPresent()) {
      document = document.with(ENTITY_TAG, about.entityTag().get());
    }
    if (about.lastModified().isPresent()) {
      document = document.with(LAST_MODIFIED, about.lastModified().get());
    }
    replace(about(address), document.text().getBytes(StandardCharsets.UTF_8));
  }

  private static void replace(ApplicationFile file, byte[] content) throws IOException {
    file.write(content, file.read());
  }

  /**
   * Removes the copies of every other address, and what a write that was cut short has left. A file
   * that cannot be removed is logged, and removed the next time.
   */
  void keepOnly(Set<String> keys) {
    for (Path file : files()) {
      Matcher name = FILE.matcher(file.getFileName().toString());
      if (name.matches() && !keys.contains(name.group(1))) {
        remove(file);
      }
    }
    try {
      ApplicationFile.removeLeftovers(directory);
    } catch (IOException e) {
      LOG.warning("What a write has left was not removed: {0}", LogValue.type(e));
    }
  }

  private static void remove(Path file) {
    try {
      new ApplicationFile(file).remove();
    } catch (IOException e) {
      LOG.warning("The copy of a calendar was not removed: {0}", LogValue.type(e));
    }
  }

  private List<Path> files() {
    try (Stream<Path> files = Files.list(directory)) {
      return files.toList();
    } catch (NoSuchFileException e) {
      return List.of();
    } catch (IOException | UncheckedIOException e) {
      LOG.warning("The copies of the calendars were not listed: {0}", LogValue.type(e));
      return List.of();
    }
  }
}
