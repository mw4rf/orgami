package orgami.app.session;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.settings.file.ImportOutcome;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsFolder;
import orgami.engine.settings.file.SettingsPart;
import orgami.store.ExportFile;

/**
 * How an export, an import or a restore of the settings ended. It holds no path, no name and no
 * text of the settings but in {@link Refused#problems}, and none of its {@code toString} has any.
 */
public sealed interface SettingsOutcome {
  /**
   * The file has the settings.
   *
   * @param counts what it has: how many palettes, pinned files and values of the arrangement, and 1
   *     for the preferences and the stylesheet. A part that this computer does not have is not in
   *     it.
   * @param palettes how many palettes are left out
   * @param stylesheet why the stylesheet that the preferences name is left out, if it is
   */
  record Exported(
      Map<SettingsPart, Integer> counts, int palettes, Optional<SettingsFolder.LeftOut> stylesheet)
      implements SettingsOutcome {
    public Exported {
      Map<SettingsPart, Integer> copy = new EnumMap<>(SettingsPart.class);
      copy.putAll(counts);
      counts = Collections.unmodifiableMap(copy);
      Objects.requireNonNull(stylesheet);
    }
  }

  /** The rules of {@link ExportFile} forbid the file of an export, which is as it was. */
  record NotExported(ExportFile.Reason reason) implements SettingsOutcome {
    public NotExported {
      Objects.requireNonNull(reason);
    }
  }

  /**
   * The file system failed during an export.
   *
   * @param certain whether the file is as it was; it may also have the settings otherwise
   */
  record ExportFailed(boolean certain) implements SettingsOutcome {}

  /**
   * Everything that was wanted is written, by an import or by a restore.
   *
   * @param atNextStart what of it applies only when orgami is opened again; all else does now
   */
  record Imported(ImportOutcome outcome, Set<ImportPlan.AtNextStart> atNextStart)
      implements SettingsOutcome {
    public Imported {
      Objects.requireNonNull(outcome);
      Set<ImportPlan.AtNextStart> copy = EnumSet.noneOf(ImportPlan.AtNextStart.class);
      copy.addAll(atNextStart);
      atNextStart = Collections.unmodifiableSet(copy);
    }
  }

  /**
   * Nothing was written, not even a copy of the settings in force.
   *
   * @param why in words, which quote nothing
   * @param problems the errors of the preferences, if they are the reason. They may quote them.
   */
  record Refused(Phrase why, List<PreferenceProblem> problems) implements SettingsOutcome {
    public Refused {
      Objects.requireNonNull(why);
      problems = List.copyOf(problems);
    }

    /** Leaves out what the problems say. */
    @Override
    public String toString() {
      return "Refused[" + why.kind() + ", problems=" + problems.size() + "]";
    }
  }

  /**
   * An import or a restore stopped after something was written, be it the copy of the settings in
   * force alone ({@link ImportOutcome#hasChanged}). That copy brings back what was there.
   *
   * @param why in words, which quote nothing
   * @param soFar what was written, and where it stopped
   */
  record Failed(Phrase why, ImportOutcome soFar) implements SettingsOutcome {
    public Failed {
      Objects.requireNonNull(why);
      Objects.requireNonNull(soFar);
    }

    @Override
    public String toString() {
      return "Failed[" + why.kind() + ", " + soFar + "]";
    }
  }

  /**
   * Nothing was looked at: {@code CLOSED}, or for an export {@code OWN_FOLDER} and {@code
   * SYNCHRONISING}. After {@code DEFECT} a part of an import may have been written.
   */
  record NotStarted(ReportOutcome.Reason reason) implements SettingsOutcome {
    public NotStarted {
      Objects.requireNonNull(reason);
    }
  }
}
