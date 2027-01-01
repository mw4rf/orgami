package orgami.app.session;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemVersions;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.ImportOutcome;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFolder;
import orgami.engine.settings.file.SettingsFolder.Collected;
import orgami.engine.settings.file.SettingsFolder.NotCollected;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsReader;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The settings of the application directory as a whole: what an export has, and what an import
 * replaces (plan/CONFIG.md §20). For the thread of the session.
 */
final class SettingsTransfer {
  private static final Log LOG = Log.of(SettingsTransfer.class);

  /** The version in the head of a file that a build writes. */
  private static final String FROM_A_BUILD = "dev";

  private static final int MEBIBYTE = 1 << 20;

  private final Environment environment;
  private final PreferencesFile preferences;
  private final SettingsFolder folder;

  SettingsTransfer(Environment environment, PreferencesFile preferences) {
    this.environment = environment;
    this.preferences = preferences;
    this.folder = new SettingsFolder(environment.dataDirectory(), environment.home());
  }

  /** Returns where a file comes from that is written now. */
  private Head head() {
    String version = SystemVersions.current().application();
    return Head.of(
        version.equals(SystemVersions.NOT_PACKAGED) ? FROM_A_BUILD : version,
        environment.writing().clock().instant(),
        switch (OperatingSystem.current()) {
          case MACOS -> SettingsFile.Platform.MACOS;
          case WINDOWS -> SettingsFile.Platform.WINDOWS;
          case LINUX -> SettingsFile.Platform.LINUX;
        });
  }

  /** Returns the settings in force, as the files have them. */
  Collected collect() {
    return folder.collect(head());
  }

  /** Counts what a settings file has of each of its parts. */
  static Map<SettingsPart, Integer> counts(SettingsFile file) {
    Map<SettingsPart, Integer> counts = new EnumMap<>(SettingsPart.class);
    for (SettingsPart part : SettingsPart.in(file)) {
      counts.put(
          part,
          switch (part) {
            case PREFERENCES, STYLESHEET -> 1;
            case PALETTES -> file.palettes().size();
            case PINNED -> file.pinned().orElseThrow().size();
            case ARRANGEMENT -> file.arrangement().size();
          });
    }
    return counts;
  }

  /** Reads a file that the user has chosen, and the settings in force. */
  SettingsLook look(Path file) {
    SettingsReader.Read read;
    try {
      if (!Files.exists(file)) {
        return refused(Kind.SETTINGS_FILE_MISSING);
      }
      // A pipe would be waited for.
      if (!Files.isRegularFile(file)) {
        return refused(Kind.SETTINGS_NOT_A_FILE);
      }
      if (Files.size(file) > SettingsReader.LARGEST) {
        return refused(Kind.SETTINGS_TOO_LARGE, SettingsReader.LARGEST / MEBIBYTE);
      }
      byte[] content;
      try (InputStream in = Files.newInputStream(file)) {
        // It may grow meanwhile: the reader refuses what is one byte too long.
        content = in.readNBytes(SettingsReader.LARGEST + 1);
      }
      switch (SettingsReader.read(content, Arrangement.PATHS)) {
        case SettingsReader.Refused refused -> {
          LOG.info("A settings file is refused: {0}", LogValue.code(refused.reason()));
          return new SettingsLook.Refused(refused.phrase(), List.of());
        }
        case SettingsReader.Read good -> read = good;
      }
    } catch (IOException e) {
      LOG.warning("A settings file was not read: {0}", LogValue.type(e));
      return refused(Kind.SETTINGS_FILE_UNREADABLE);
    }
    return switch (collect()) {
      case NotCollected why -> new SettingsLook.Refused(why.phrase(), why.problems());
      case SettingsFolder.Found found -> new SettingsLook.Readable(read, found.file());
    };
  }

  private static SettingsLook refused(Kind kind, Object... arguments) {
    return new SettingsLook.Refused(Phrase.of(kind, arguments), List.of());
  }

  ImportPlan.Result plan(
      SettingsLook.Readable look, Set<SettingsPart> choice, Map<String, String> roots) {
    return ImportPlan.of(
        look.current(), look.read(), choice, roots, folder.home(), folder.exists());
  }

  /** Writes what a plan says. Nobody has read the preferences again then. */
  SettingsOutcome carryOut(ImportPlan plan, Optional<Keeper> keeper) {
    ImportOutcome outcome = folder.apply(plan, new ApplicationSink(keeper), head());
    if (outcome.isComplete()) {
      return new SettingsOutcome.Imported(outcome, plan.atNextStart());
    }
    ImportOutcome.Reason reason = outcome.stop().orElseThrow().reason();
    if (!outcome.written().isEmpty()) {
      return new SettingsOutcome.Failed(reason.phrase(), outcome);
    }
    return new SettingsOutcome.Refused(
        reason.phrase(),
        reason == ImportOutcome.Reason.PREFERENCES_HERE_HAVE_ERRORS
                && collect() instanceof NotCollected why
            ? why.problems()
            : List.of());
  }

  /** As {@link #carryOut}, with the newest copy of former settings that can be read. */
  SettingsOutcome restore(Optional<Keeper> keeper) {
    Optional<Copy> copy = former();
    if (copy.isEmpty()) {
      return new SettingsOutcome.Refused(Phrase.of(Kind.SETTINGS_NO_FORMER), List.of());
    }
    return switch (collect()) {
      case NotCollected why -> new SettingsOutcome.Refused(why.phrase(), why.problems());
      case SettingsFolder.Found found ->
          switch (ImportPlan.restoring(
              found.file(), copy.get().settings(), folder.home(), folder.exists())) {
            case ImportPlan.Refused why ->
                new SettingsOutcome.Refused(why.phrase(), why.problems());
            case ImportPlan.Planned(ImportPlan plan) -> carryOut(plan, keeper);
          };
    };
  }

  /** A copy of former settings that can be read. */
  private record Copy(Instant instant, SettingsReader.Read settings) {}

  private Optional<Copy> former() {
    return folder.former().stream()
        .filter(copy -> copy.content() instanceof SettingsReader.Read)
        .map(copy -> new Copy(copy.instant(), (SettingsReader.Read) copy.content()))
        .findFirst();
  }

  /** Returns when the settings were kept that {@link #restore} puts back; empty for none. */
  Optional<Instant> formerInstant() {
    return folder.hasFormer() ? former().map(Copy::instant) : Optional.empty();
  }

  /** Puts the preferences where the session knows them, and the rest where the window does. */
  private final class ApplicationSink implements SettingsFolder.Sink {
    private final Optional<Keeper> keeper;
    private final SettingsFolder.Sink files = folder.files();

    ApplicationSink(Optional<Keeper> keeper) {
      this.keeper = keeper;
    }

    @Override
    public boolean preferences(String text, Optional<String> expected) throws IOException {
      return preferences.replace(text, expected);
    }

    @Override
    public void pinned(List<String> places) throws IOException {
      if (keeper.isPresent()) {
        keeper.get().pinned(places);
      } else {
        files.pinned(places);
      }
    }

    @Override
    public void arrangement(Map<PreferencePath, Object> values) throws IOException {
      if (keeper.isPresent()) {
        keeper.get().arrangement(values);
      } else {
        files.arrangement(values);
      }
    }
  }
}
