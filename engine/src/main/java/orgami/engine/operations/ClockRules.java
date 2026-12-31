package orgami.engine.operations;

import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.LogPreferences.ClockDrawer;

/**
 * Where the clock lines of one entry go: what the preferences say, unless a {@code
 * CLOCK_INTO_DRAWER} property replaces it (oracle {@code clock-in-log-into-drawer-property}).
 *
 * @param drawer the drawer; empty for the body
 * @param fromLine the number of clock lines, the new one included, from which there is a drawer. It
 *     does not matter where the drawer already exists (oracle {@code clock-in-drawer-number*},
 *     {@code clock-in-drawer-from-*}).
 * @param newestFirst whether the line goes before the older ones
 */
record ClockRules(Optional<String> drawer, int fromLine, boolean newestFirst) {
  private static final String STANDARD_DRAWER = "LOGBOOK";

  static ClockRules of(EntryInfo entry) {
    LogRules log = LogRules.of(entry);
    LogPreferences preferences = entry.file().settings().log();
    String logDrawer = log.drawer().orElse(STANDARD_DRAWER);
    Optional<String> own =
        InheritedText.of(entry, "CLOCK_INTO_DRAWER").filter(text -> !text.isBlank());
    if (own.isEmpty()) {
      Optional<String> drawer =
          switch (preferences.clockIntoDrawer()) {
            case ClockDrawer.SameAsLog _, ClockDrawer.FromLine _ -> Optional.of(logDrawer);
            case ClockDrawer.Body _ -> Optional.empty();
            case ClockDrawer.Named(String name) -> Optional.of(name);
          };
      int fromLine =
          preferences.clockIntoDrawer() instanceof ClockDrawer.FromLine(int lines) ? lines : 1;
      return new ClockRules(drawer, fromLine, log.newestFirst());
    }
    String text = own.get();
    if (text.matches("[0-9]+")) {
      return new ClockRules(Optional.of(logDrawer), number(text), log.newestFirst());
    }
    Optional<String> drawer =
        switch (text) {
          case "nil" -> Optional.empty();
          case "t" -> Optional.of(logDrawer);
          default -> Optional.of(text);
        };
    return new ClockRules(drawer, 1, log.newestFirst());
  }

  private static int number(String digits) {
    try {
      return Integer.parseInt(digits);
    } catch (NumberFormatException e) {
      return Integer.MAX_VALUE;
    }
  }
}
