package presence;

import java.util.List;

/** Command line of the prototype. Durations are in seconds; 0 means never. */
record Options(
    int closeAfter,
    int quitAfter,
    int limit,
    boolean cleanUp,
    boolean requestPermission) {

  /** Without this argument the prototype shows nothing and ends at once (AGENTS.md §2 rule 8). */
  static final String CONSENT = "--i-am-at-the-screen";

  static Options parse(String[] args) {
    List<String> list = List.of(args);
    if (!list.contains(CONSENT)) {
      System.err.println("This program shows a window and more; it needs " + CONSENT);
      System.exit(2);
    }
    return new Options(
        number(list, "--close-after=", 0),
        number(list, "--quit-after=", 0),
        number(list, "--limit=", 40),
        !list.contains("--no-clean-up"),
        list.contains("--request-permission"));
  }

  private static int number(List<String> args, String prefix, int otherwise) {
    for (String arg : args) {
      if (arg.startsWith(prefix)) {
        return Integer.parseInt(arg.substring(prefix.length()));
      }
    }
    return otherwise;
  }
}
