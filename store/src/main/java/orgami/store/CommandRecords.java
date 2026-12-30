package orgami.store;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import orgami.orgcore.text.Utf8;
import orgami.store.WriteCoordinator.Course;

/**
 * The commands of several writes that are under way, on record in {@code commands/commands.toml} of
 * the application directory, so that the next start can tell what a stop has left of them. Names of
 * operations and paths, never content.
 *
 * <p>It is only for telling: the safety of the files is in the backups and the journal. So a record
 * that cannot be written keeps no command from being made.
 *
 * <p>A transaction of a command is recognised in the journal by its identifier, which is made from
 * that of the command. A write of another command is never taken for one of this one.
 */
final class CommandRecords {
  /**
   * One command.
   *
   * @param files one for each write that is meant to be made, in their order; absolute, with
   *     symbolic links resolved
   */
  record Entry(UUID command, Instant time, String operation, Course course, List<Path> files) {
    Entry {
      files = List.copyOf(files);
    }

    boolean has(UUID transaction) {
      long place = transaction.getLeastSignificantBits() - command.getLeastSignificantBits();
      return transaction.getMostSignificantBits() == command.getMostSignificantBits()
          && place > 0
          && place <= Integer.MAX_VALUE;
    }
  }

  /**
   * What the last session has left.
   *
   * @param unreadable the file, if it was there and could not be understood
   */
  record Found(List<Entry> entries, Optional<Path> unreadable) {}

  private static final Log LOG = Log.of(CommandRecords.class);
  private static final String HEAD = "version = 1\n";

  private final FileOps ops;
  private final ApplicationFile file;
  private final List<Entry> underWay = new ArrayList<>();

  /** Whether the file may hold a command that has ended. */
  private boolean outdated;

  CommandRecords(FileOps ops, Path application) {
    this.ops = ops;
    this.file = new ApplicationFile(ops, application.resolve("commands").resolve("commands.toml"));
  }

  /** Returns the identifier of a transaction of a command, counted from 1. */
  static UUID transaction(UUID command, int count) {
    return new UUID(command.getMostSignificantBits(), command.getLeastSignificantBits() + count);
  }

  /** Reads what the last session has left and removes it: it is told once. */
  Found take() {
    Optional<byte[]> content;
    boolean failed = false;
    try {
      content = file.read();
    } catch (IOException e) {
      LOG.warning("the record of a command cannot be read");
      content = Optional.empty();
      failed = true;
    }
    Optional<List<Entry>> entries = content.flatMap(CommandRecords::parse);
    boolean unreadable = failed || content.isPresent() && entries.isEmpty();
    removeTempFiles();
    if (failed || content.isPresent()) {
      save();
    }
    return new Found(
        entries.orElse(List.of()), unreadable ? Optional.of(file.path()) : Optional.empty());
  }

  void begin(Entry entry) {
    underWay.add(entry);
    save();
  }

  void end(UUID command) {
    if (underWay.removeIf(entry -> entry.command().equals(command))) {
      save();
    }
  }

  /** Tries again to remove what has ended. What is still under way stays on record. */
  void close() {
    if (outdated) {
      save();
    }
  }

  private void save() {
    try {
      if (underWay.isEmpty()) {
        file.remove();
      } else {
        file.write(Utf8.encode(text(underWay)), file.read());
      }
      outdated = false;
    } catch (IOException e) {
      outdated = true;
      LOG.warning("the record of a command cannot be written or removed");
    }
  }

  /** A stop may have left one while the record was being written. No other file is in there. */
  private void removeTempFiles() {
    try {
      for (Path path : ops.list(file.path().getParent())) {
        if (TempFileName.matches(path)) {
          ops.delete(path);
        }
      }
    } catch (FileOpsException e) {
      // There is no directory yet, or the file stays: its name says what it is.
    }
  }

  // --- The format -------------------------------------------------------------

  static String text(List<Entry> entries) {
    StringBuilder text = new StringBuilder(HEAD);
    for (Entry entry : entries) {
      text.append("\n[[command]]\n");
      text.append("id = ").append(quoted(entry.command().toString()));
      text.append("time = ").append(quoted(entry.time().toString()));
      text.append("operation = ").append(quoted(entry.operation()));
      text.append("course = ").append(quoted(entry.course().name().toLowerCase(Locale.ROOT)));
      text.append("files = [\n");
      entry
          .files()
          .forEach(path -> text.append(quoted(path.toString()).stripTrailing()).append(",\n"));
      text.append("]\n");
    }
    return text.toString();
  }

  /** Returns a basic string of TOML and the end of the line. */
  private static String quoted(String value) {
    StringBuilder quoted = new StringBuilder("\"");
    for (char c : value.toCharArray()) {
      if (c == '"' || c == '\\') {
        quoted.append('\\').append(c);
      } else if (c < ' ' || c == 0x7f) {
        quoted.append(String.format(Locale.ROOT, "\\u%04X", (int) c));
      } else {
        quoted.append(c);
      }
    }
    return quoted.append("\"\n").toString();
  }

  /** Reads what {@link #text} writes, and nothing else. */
  static Optional<List<Entry>> parse(byte[] content) {
    if (!(Utf8.decode(content) instanceof Utf8.Decoded.Valid valid)) {
      return Optional.empty();
    }
    try {
      List<Entry> entries = new ArrayList<>();
      Iterator<String> lines = valid.source().text().lines().iterator();
      lines.next();
      while (lines.hasNext()) {
        lines.next();
        lines.next();
        UUID command = UUID.fromString(value(lines.next()));
        Instant time = Instant.parse(value(lines.next()));
        String operation = value(lines.next());
        Course course = Course.valueOf(value(lines.next()).toUpperCase(Locale.ROOT));
        lines.next();
        List<Path> files = new ArrayList<>();
        for (String line = lines.next(); !line.equals("]"); line = lines.next()) {
          files.add(Path.of(value(line)));
        }
        entries.add(new Entry(command, time, operation, course, files));
      }
      // Whatever was skipped or misread shows here.
      return Arrays.equals(Utf8.encode(text(entries)), content)
          ? Optional.of(entries)
          : Optional.empty();
    } catch (NoSuchElementException
        | IllegalArgumentException
        | IndexOutOfBoundsException
        | DateTimeException e) {
      return Optional.empty();
    }
  }

  /** Returns the string between the first quotation mark of a line and the last one. */
  private static String value(String line) {
    String quoted = line.substring(line.indexOf('"') + 1, line.lastIndexOf('"'));
    StringBuilder value = new StringBuilder();
    for (int i = 0; i < quoted.length(); i++) {
      char c = quoted.charAt(i);
      if (c != '\\') {
        value.append(c);
      } else if (quoted.charAt(++i) == 'u') {
        value.append((char) Integer.parseInt(quoted.substring(i + 1, i + 5), 16));
        i += 4;
      } else {
        value.append(quoted.charAt(i));
      }
    }
    return value.toString();
  }
}
