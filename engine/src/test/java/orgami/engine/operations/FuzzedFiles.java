package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import orgami.engine.preferences.Preferences;

/**
 * Org files for {@link OperationFuzzer}: those of {@link GeneratedFilesTest}, and the files of the
 * oracle cases under their own settings, both damaged line by line and character by character. All
 * of it is synthetic. The generators of {@code org-core} are in the tests of another module, which
 * this one does not see.
 */
final class FuzzedFiles {
  private static final List<Input> CASES = cases();

  /** What {@link GeneratedFilesTest} does not have. */
  private static final String[] LINES = {
    ":PROPERTIES:\n:LOG_INTO_DRAWER: END\n:END:",
    ":PROPERTIES:\n:LOG_INTO_DRAWER: properties\n:END:",
    ":PROPERTIES:\n:LOG_INTO_DRAWER: t\n:Effort:   1:00\n:END:",
    "\t:LOGBOOK:\n\t- old\n\n\n\t:END:",
    ":LOGBOOK:\n#+begin_example\n:END:",
    ":LOGBOOK:\n\n:END:",
    "#+begin_quote\n:LOGBOOK:\n- old\n:END:\n#+end_quote",
    "- item\n  :LOGBOOK:\n  - old\n  :END:",
    "#+begin_quote",
    "#+end_quote",
    "#+end_src",
    ":X:",
    "SCHEDULED: <2026-01-05 Mon 10:00-11:00 ++1d -2d> DEADLINE: <2026-02-30>",
    "\tSCHEDULED: <2026-01-05 Mon>",
    "******** TODO deep :x:",
    "* TODO [#A] COMMENT a [1/2] :ARCHIVE:x:",
    "* COMMENT",
    "* :x:",
    "* [#C]",
    "*\tb",
    "<2026-01-05 Mon>--<2026-01-07 Wed>",
    "1. [ ] a [%]\n2. [@5] [-] b",
    "| a | [1/2] |",
    "[fn:1] note",
    "#+STARTUP: logdrawer lognotereschedule logredeadline",
    "#+TODO: NEXT(n!) | GONE(@/!)",
    "#+TAGS: x(x) { y(y) z(z) }",
    "CLOCK: [2026-01-05 Mon 10:00]--[2026-01-05 Mon 11:00] =>  1:00",
    "CLOCK: [2024-01-02 Tue 08:00]",
    "  CLOCK: [2024-01-02 Tue 08:00] \n  text",
    ":LOGBOOK:\nCLOCK: [2024-01-02 Tue 08:00]\n:END:",
    "- item\n  CLOCK: [2024-01-02 Tue 08:00]",
    "clock: [2024-01-02 08:00-09:00]",
    "#+STARTUP: lognoteclock-out",
    ":PROPERTIES:\n:CLOCK_INTO_DRAWER: 3\n:END:",
    "\u00A0",
    "\f",
    "\u2028",
    "x\r"
  };

  /** A file and the preferences under which it is read. */
  record Input(Preferences preferences, String text) {}

  private FuzzedFiles() {}

  private static List<Input> cases() {
    // Most cases have the settings of another one.
    Map<List<String>, Optional<Preferences>> known = new HashMap<>();
    List<Input> inputs = new ArrayList<>();
    for (OperationCase one : OperationCase.all().values()) {
      for (String profile : one.profiles()) {
        known
            .computeIfAbsent(
                List.of(profile, one.settings()), _ -> preferences(profile, one.settings()))
            .ifPresent(preferences -> inputs.add(new Input(preferences, one.input())));
      }
    }
    return List.copyOf(inputs);
  }

  /** Empty for a capture template that only the oracle accepts (capture-datetree-under-heading). */
  private static Optional<Preferences> preferences(String profile, String settings) {
    try {
      return Optional.of(Profiles.preferences(profile, settings));
    } catch (AssertionError _) {
      return Optional.empty();
    }
  }

  static Input input(long seed) {
    Random random = new Random(seed);
    if (random.nextInt(3) == 0) {
      Input one = CASES.get(random.nextInt(CASES.size()));
      return new Input(one.preferences(), damaged(random, one.text()));
    }
    Preferences preferences =
        orgami.engine.Files.preferences(
            GeneratedFilesTest.PREFERENCES[random.nextInt(GeneratedFilesTest.PREFERENCES.length)]);
    String text = GeneratedFilesTest.text(random);
    return new Input(preferences, random.nextInt(4) == 0 ? text : damaged(random, text));
  }

  private static String damaged(Random random, String text) {
    // The terminators stay with their lines.
    List<String> lines = new ArrayList<>(Arrays.asList(text.split("(?<=\n)")));
    String ending = text.contains("\r\n") ? "\r\n" : "\n";
    for (int i = random.nextInt(6); i > 0 && !lines.isEmpty(); i--) {
      int at = random.nextInt(lines.size());
      switch (random.nextInt(8)) {
        case 0 -> lines.remove(at);
        case 1 -> lines.add(random.nextInt(lines.size() + 1), lines.get(at));
        case 2 -> Collections.swap(lines, at, random.nextInt(lines.size()));
        case 3 -> lines.set(at, damagedLine(random, lines.get(at)));
        default ->
            lines.add(at, LINES[random.nextInt(LINES.length)].replace("\n", ending) + ending);
      }
    }
    return String.join("", lines);
  }

  private static String damagedLine(Random random, String line) {
    StringBuilder result = new StringBuilder(line);
    int at = random.nextInt(line.length() + 1);
    switch (random.nextInt(3)) {
      case 0 -> result.delete(at, Math.min(line.length(), at + 1 + random.nextInt(4)));
      case 1 -> result.insert(at, " \t:*[]<>-\n\r\u00A0".charAt(random.nextInt(12)));
      default -> result.insert(at, line, at, Math.min(line.length(), at + 1 + random.nextInt(8)));
    }
    // Half of a character is not in any file.
    return new String(
        result.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
        java.nio.charset.StandardCharsets.UTF_8);
  }
}
