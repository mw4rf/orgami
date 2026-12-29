package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Entry;

/**
 * Texts that look like the target of a case, put around it. The operation must do the same edit,
 * and leave them alone.
 */
enum HostileNeighbours {
  /** Entries before those of the case, one of them with the title of the target. */
  BEFORE {
    @Override
    Optional<Wrapped> around(OperationCase one, String input, String expected) {
      int first = firstHeadline(one, input);
      String before = entries(one);
      return expected.startsWith(input.substring(0, first))
          ? Optional.of(
              new Wrapped(
                  inserted(input, first, before),
                  inserted(expected, first, before),
                  (int) before.lines().filter(line -> line.matches("\\*+ .*")).count()))
          : Optional.empty();
    }
  },

  /** The same entries after those of the case. */
  AFTER {
    @Override
    Optional<Wrapped> around(OperationCase one, String input, String expected) {
      String newline = input.contains("\r\n") ? "\r\n" : "\n";
      String gap = input.endsWith("\n") ? "" : newline;
      // A text that was complete before the change has no newline to get from it.
      String end = expected.endsWith("\n") ? "" : newline;
      String after = entries(one).replace("\n", newline);
      return Optional.of(new Wrapped(input + gap + after, expected + end + after, 0));
    }
  },

  /** Lines at the end of the text of the target itself. */
  INSIDE {
    @Override
    Optional<Wrapped> around(OperationCase one, String input, String expected) {
      Step step = one.steps().getFirst();
      if (step.target().isEmpty()
          || !step.file().equals(OperationCase.INPUT)
          || !input.endsWith("\n")) {
        return Optional.empty();
      }
      OrgFile file = parsed(one, input);
      Entry target = file.document().allEntries().get(Replay.locate(file, step.target().get(), 0));
      String tail = input.substring(target.ownSpan().end());
      return expected.endsWith(tail)
          ? Optional.of(
              new Wrapped(
                  inserted(input, input.length() - tail.length(), BODY),
                  inserted(expected, expected.length() - tail.length(), BODY),
                  0))
          : Optional.empty();
    }
  };

  /** Nothing here closes a drawer: a case may have one that is open. */
  private static final String BODY =
      """
      #+begin_example
       * TODO zz
      SCHEDULED: <2020-01-01 Wed> CLOSED: [2020-01-01 Wed 10:00]
      #+end_example
      SCHEDULED: <2020-01-01 Wed> CLOSED: [2020-01-01 Wed 10:00]
      CLOSED: [2020-01-01 Wed 10:00]
      :LOGBOOK_OLD:
      - State "DONE"       from "TODO"       [2020-01-01 Wed 10:00]
      :LOGBOOK:
      """;

  /**
   * A text with neighbours.
   *
   * @param shift how many entries come before those of the case
   */
  record Wrapped(String input, String expected, int shift) {}

  abstract Optional<Wrapped> around(OperationCase one, String input, String expected);

  /** Entries of the first level, the last one without anything that others inherit. */
  private static String entries(OperationCase one) {
    String title = title(one);
    Step step = one.steps().getFirst();
    // The command on the whole file is right to change a cookie there.
    boolean everywhere = step.command().equals("org-update-statistics-cookies") && step.has(0);
    return """
    * TODO %1$s
    SCHEDULED: <2020-01-01 Wed> CLOSED: [2020-01-01 Wed 10:00]
    :LOGBOOK:
    - State "TODO"       from              [2020-01-01 Wed 10:00]
    :END:
    #+begin_src org
    * TODO %1$s
    :LOGBOOK:
    :END:
    #+end_src
    ** %1$s%2$s
    :END:
    CLOSED: [2020-01-01 Wed 10:00]
    * DONE %1$s :a:
    :PROPERTIES:
    :LOGGING:  nil
    :END:
    :LOGBOOK:
    #+begin_example
    * zz
    """
        .formatted(title, everywhere ? "" : " [1/2]");
  }

  /** Not a title with a cookie: the command on the whole file would count for it too. */
  private static String title(OperationCase one) {
    String title = one.steps().getFirst().target().orElse("zz");
    return title.isEmpty() || title.indexOf('[') >= 0 ? "zz" : title;
  }

  private static OrgFile parsed(OperationCase one, String text) {
    Preferences preferences = Profiles.preferences(one.profiles().getFirst(), one.settings());
    return Harness.file(preferences, text);
  }

  private static int firstHeadline(OperationCase one, String text) {
    List<Entry> entries = parsed(one, text).document().allEntries();
    int start = entries.isEmpty() ? text.length() : entries.getFirst().span().start();
    return start == 0 && text.startsWith("\uFEFF") ? 1 : start;
  }

  private static String inserted(String text, int at, String lines) {
    String own = text.contains("\r\n") ? lines.replace("\n", "\r\n") : lines;
    return text.substring(0, at) + own + text.substring(at);
  }
}
