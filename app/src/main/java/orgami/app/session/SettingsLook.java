package orgami.app.session;

import java.util.List;
import java.util.Objects;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsReader;

/** What was found of a settings file that the user has chosen. Nothing was changed. */
public sealed interface SettingsLook {
  /**
   * It cannot be imported.
   *
   * @param why in words, which quote nothing
   * @param problems the errors of the preferences of this computer, if they are the reason. They
   *     may quote them.
   */
  record Refused(Phrase why, List<PreferenceProblem> problems) implements SettingsLook {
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
   * It can be read. Whether its preferences are right is said by the plan: {@link
   * Session#planImport}.
   *
   * @param current the settings of this computer at the same moment, which the plan is made for
   */
  record Readable(SettingsReader.Read read, SettingsFile current) implements SettingsLook {
    public Readable {
      Objects.requireNonNull(read);
      Objects.requireNonNull(current);
    }
  }
}
