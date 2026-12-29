package orgami.app.testing;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.GroupBy;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;
import orgami.orgcore.text.SourceText;

/** The demonstration file with its preferences, and made-up agendas of any length. */
public final class SampleAgenda {
  /** A Wednesday. */
  public static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** For views that do not ask for the agenda. */
  public static final AgendaSource NO_AGENDA =
      (_, _, _, _) -> {
        throw new AssertionError("no block asks for the agenda");
      };

  private SampleAgenda() {}

  public static Preferences preferences() {
    return new PreferencesReader().read(resource("/demo/preferences.toml")).preferences();
  }

  public static FileOutline demo() {
    return outline(preferences(), resource("/demo/demo.org"));
  }

  public static FileOutline outline(Preferences preferences, String text) {
    return FileOutline.of(
        new SettingsReader(preferences).read(Path.of("demo.org"), SourceText.of(text)));
  }

  /** Returns a view of the sample preferences. */
  public static ViewPreferences view(String name) {
    return preferences().views().stream()
        .filter(view -> view.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  /** Makes a view of one block. */
  public static ViewPreferences view(String query, GroupBy groupBy) {
    return new ViewPreferences(
        "Test",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "", query, Optional.empty(), groupBy, List.of(), List.of(), Optional.empty())));
  }

  public static ViewResult evaluate(ViewPreferences view, FileOutline... files) {
    return new ViewEvaluator(preferences(), NO_AGENDA).evaluate(view, List.of(files), TODAY);
  }

  /** Writes entries that use the keywords and the tags of the preferences, 25 for each day. */
  public static String synthetic(Preferences preferences, int entries) {
    List<String> keywords = preferences.todo().keywords().keySet().stream().sorted().toList();
    List<String> tags = preferences.tags().colors().keySet().stream().sorted().toList();
    StringBuilder text = new StringBuilder("#+CATEGORY: Synthetic\n");
    for (int i = 0; i < entries; i++) {
      LocalDate day = TODAY.minusDays(20).plusDays(i / 25);
      text.append("* ").append(keywords.get(i % keywords.size())).append(' ');
      if (i % 7 == 0) {
        text.append("[#").append((char) ('A' + i % 3)).append("] ");
      }
      text.append("Entry ").append(i + 1).append(" with *bold* and =code= in its title");
      if (i % 3 == 0) {
        text.append(" :").append(tags.get(i % tags.size())).append(':');
      }
      text.append("\nDEADLINE: <")
          .append(DateTimeFormatter.ISO_LOCAL_DATE.format(day))
          .append(' ')
          .append(day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
          .append(">\n");
    }
    return text.toString();
  }

  private static String resource(String name) {
    try (InputStream stream = SampleAgenda.class.getResourceAsStream(name)) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
