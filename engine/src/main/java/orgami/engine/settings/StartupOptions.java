package orgami.engine.settings;

import java.util.Locale;
import java.util.Optional;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.StartupPreferences.Folding;

/**
 * Applies the options of {@code #+STARTUP:} lines that have an equivalent in the preferences. The
 * others only concern the display of Emacs and are ignored, as are words that are no option. The
 * last option on a subject wins.
 */
final class StartupOptions {
  /** The drawer that Org uses when it is only told to use one. */
  private static final String LOGBOOK = "LOGBOOK";

  private Folding folded;
  private LogMode done;
  private Optional<String> intoDrawer;
  private LogMode reschedule;
  private LogMode redeadline;
  private LogMode repeat;
  private boolean statesOrderReversed;
  private final LogPreferences preferred;
  private boolean persistentTags = true;
  private boolean oddLevels;

  /** Org has two names for it; its default is to show none. */
  private boolean imagesShown;

  StartupOptions(Preferences preferences) {
    LogPreferences log = preferences.log();
    folded = preferences.startup().folded();
    done = log.done();
    intoDrawer = log.intoDrawer();
    reschedule = log.reschedule();
    redeadline = log.redeadline();
    repeat = log.repeat();
    statesOrderReversed = log.statesOrderReversed();
    preferred = log;
  }

  void add(String line) {
    for (String word : Words.of(line)) {
      String option = word.toLowerCase(Locale.ROOT);
      switch (option) {
        case "fold" -> folded = Folding.FOLD;
        case "nofold" -> folded = Folding.NO_FOLD;
        case "logdone" -> done = LogMode.TIME;
        case "lognotedone" -> done = LogMode.NOTE;
        case "nologdone" -> done = LogMode.NONE;
        case "logdrawer" -> intoDrawer = Optional.of(LOGBOOK);
        case "nologdrawer" -> intoDrawer = Optional.empty();
        case "logreschedule" -> reschedule = LogMode.TIME;
        case "lognotereschedule" -> reschedule = LogMode.NOTE;
        case "nologreschedule" -> reschedule = LogMode.NONE;
        case "logredeadline" -> redeadline = LogMode.TIME;
        case "lognoteredeadline" -> redeadline = LogMode.NOTE;
        case "nologredeadline" -> redeadline = LogMode.NONE;
        case "logrepeat" -> repeat = LogMode.TIME;
        case "lognoterepeat" -> repeat = LogMode.NOTE;
        case "nologrepeat" -> repeat = LogMode.NONE;
        case "logstatesreversed" -> statesOrderReversed = true;
        case "nologstatesreversed" -> statesOrderReversed = false;
        case "inlineimages", "linkpreviews" -> imagesShown = true;
        case "noinlineimages", "nolinkpreviews" -> imagesShown = false;
        case "noptag" -> persistentTags = false;
        case "odd" -> oddLevels = true;
        case "oddeven" -> oddLevels = false;
        default -> {
          for (Folding folding : Folding.values()) {
            if (folding.word().equals(option)) {
              folded = folding;
            }
          }
        }
      }
    }
  }

  Folding folded() {
    return folded;
  }

  /** Returns whether the images that the text links to are shown when it is opened. */
  boolean imagesShown() {
    return imagesShown;
  }

  LogPreferences log() {
    return new LogPreferences(
        done,
        intoDrawer,
        reschedule,
        redeadline,
        repeat,
        statesOrderReversed,
        preferred.clockIntoDrawer(),
        preferred.refile(),
        preferred.clockOutNote(),
        preferred.doneWithTime(),
        preferred.keepClosed());
  }

  boolean oddLevels() {
    return oddLevels;
  }

  /** Returns whether the tags of the preferences are offered in the file. */
  boolean persistentTags() {
    return persistentTags;
  }
}
