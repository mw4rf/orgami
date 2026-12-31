package orgami.cli.apply;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import orgami.engine.operations.NoteInput;

/**
 * The words after the name of the command. Whoever reads one takes it away; {@link #requireNone}
 * then says that something was given and not used, so that no argument is ever ignored.
 */
final class Arguments {
  /** The options without a value. Every other one takes the next word, whatever it is. */
  private static final Set<String> FLAGS =
      Set.of(
          "--close-running",
          "--cancel-running",
          "--write",
          "--diff",
          "--despite-lock",
          "--create",
          "--leave-links",
          "--no-note",
          "--no-state",
          "--continue-far",
          "--end-repetition",
          "--none",
          "--up",
          "--down",
          "--again",
          "--range",
          "--after",
          "--after-parent",
          "--above",
          "--child",
          "--task",
          "--first",
          "--last",
          "--alone",
          "--every-level",
          "--subtree");

  /** The options that can be there several times. */
  private static final Set<String> REPEATED = Set.of("--under", "--property");

  private final Path base;
  private final Deque<String> words = new ArrayDeque<>();
  private final Map<String, List<String>> options = new LinkedHashMap<>();

  /**
   * @param base where relative paths of files start
   */
  Arguments(List<String> arguments, Path base) {
    this.base = base;
    for (int i = 0; i < arguments.size(); i++) {
      String word = arguments.get(i);
      if (!word.startsWith("--")) {
        words.add(word);
        continue;
      }
      List<String> values = options.computeIfAbsent(word, _ -> new ArrayList<>());
      if (!values.isEmpty() && !REPEATED.contains(word)) {
        throw Stopped.wrong(shown(word) + " is there twice");
      }
      if (FLAGS.contains(word)) {
        values.add("");
      } else if (++i == arguments.size()) {
        throw Stopped.wrong("unknown option, or a value is expected after " + shown(word));
      } else {
        values.add(arguments.get(i));
      }
    }
  }

  /** An unknown option may be a text of the user that starts with two hyphens. */
  private static String shown(String option) {
    return option.matches("--[a-z-]{1,30}") ? option : "an option";
  }

  Optional<String> word() {
    return Optional.ofNullable(words.poll());
  }

  String word(String what) {
    return word().orElseThrow(() -> Stopped.wrong(what + " is expected"));
  }

  boolean flag(String name) {
    if (!FLAGS.contains(name)) {
      throw new IllegalStateException("not declared as an option without a value: " + name);
    }
    return options.remove(name) != null;
  }

  Optional<String> option(String name) {
    if (FLAGS.contains(name) || REPEATED.contains(name)) {
      throw new IllegalStateException("not an option with one value: " + name);
    }
    return Optional.ofNullable(options.remove(name)).map(List::getFirst);
  }

  /**
   * Reads the value of an option.
   *
   * @param reader throws an {@link IllegalArgumentException} for a wrong value; it is not quoted
   */
  <T> Optional<T> option(String name, Function<String, T> reader) {
    return option(name).map(value -> read(name, value, reader));
  }

  <T> T required(String name, Function<String, T> reader) {
    return option(name, reader).orElseThrow(() -> Stopped.wrong(name + " is expected"));
  }

  String required(String name) {
    return required(name, Function.identity());
  }

  /** Returns every value of an option that can be repeated. */
  List<String> all(String name) {
    if (!REPEATED.contains(name)) {
      throw new IllegalStateException("not declared as repeated: " + name);
    }
    return Optional.ofNullable(options.remove(name)).orElse(List.of());
  }

  private static <T> T read(String name, String value, Function<String, T> reader) {
    try {
      return reader.apply(value);
    } catch (IllegalArgumentException e) {
      throw Stopped.wrong("wrong value of " + name);
    }
  }

  /** Reads a path of a file that is no part of the workspace. */
  Optional<Path> path(String name) {
    return option(name).map(written -> resolved(base, written));
  }

  Path base() {
    return base;
  }

  private static Path resolved(Path base, String written) {
    try {
      return base.resolve(written).toAbsolutePath().normalize();
    } catch (InvalidPathException e) {
      throw Stopped.wrong("not a path");
    }
  }

  /** Returns a text given by {@code --name TEXT}, or by {@code --name-file FILE}. */
  Optional<String> text(String name) {
    Optional<String> text = option(name);
    Optional<Path> file = path(name + "-file");
    if (text.isPresent() && file.isPresent()) {
      throw Stopped.wrong(name + " and " + name + "-file exclude each other");
    }
    return text.or(() -> file.map(path -> read(name + "-file", path)));
  }

  /** Returns the content of the file that an option names, as it is. */
  byte[] requiredBytes(String name) {
    Path file = path(name).orElseThrow(() -> Stopped.wrong(name + " is expected"));
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw unreadable(name, e);
    }
  }

  String requiredText(String name) {
    return text(name).orElseThrow(() -> Stopped.wrong(name + " or " + name + "-file is expected"));
  }

  private static Stopped unreadable(String option, IOException e) {
    return Stopped.wrong(
        "the file of " + option + " cannot be read: " + e.getClass().getSimpleName());
  }

  private static String read(String option, Path file) {
    try {
      return StandardCharsets.UTF_8
          .newDecoder()
          .decode(ByteBuffer.wrap(Files.readAllBytes(file)))
          .toString();
    } catch (CharacterCodingException e) {
      throw Stopped.wrong("the file of " + option + " is not valid UTF-8");
    } catch (IOException e) {
      throw unreadable(option, e);
    }
  }

  /**
   * Returns the note that answers the question of an operation. The newline that ends a file of a
   * note is not a line of it.
   */
  NoteInput note() {
    Optional<String> text = text("--note");
    boolean none = flag("--no-note");
    if (none && text.isPresent()) {
      throw Stopped.wrong("--no-note excludes a note");
    }
    return none
        ? new NoteInput.Cancelled()
        : text.<NoteInput>map(note -> new NoteInput.Text(note.replaceFirst("\\r?\\n\\z", "")))
            .orElseGet(NoteInput.Unasked::new);
  }

  /** Returns the one of these options without a value that is there. */
  Optional<String> oneOf(String... names) {
    Set<String> found = new HashSet<>();
    for (String name : names) {
      if (flag(name)) {
        found.add(name);
      }
    }
    if (found.size() > 1) {
      throw Stopped.wrong(String.join(", ", names) + " exclude each other");
    }
    return found.stream().findFirst();
  }

  /** Requires that everything was read. */
  void requireNone() {
    if (!options.isEmpty()) {
      throw Stopped.wrong(
          shown(options.keySet().iterator().next()) + " is unknown, or has no use here");
    }
    if (!words.isEmpty()) {
      throw Stopped.wrong("one argument too many");
    }
  }
}
