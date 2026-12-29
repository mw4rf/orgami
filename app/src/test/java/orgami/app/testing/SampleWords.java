package orgami.app.testing;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import orgami.app.session.SessionState;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Trees;

/** What the user of a sample wrote, to be looked for where nothing of it may be. */
public final class SampleWords {
  private SampleWords() {}

  /** Returns those of the words that a text has, each as a whole word. */
  public static Set<String> in(String text, Set<String> words) {
    return words.stream()
        .filter(word ->
            Pattern.compile("(?<![\\p{L}\\p{N}_])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}_])")
                .matcher(text)
                .find())
        .collect(Collectors.toCollection(TreeSet::new));
  }

  /** The names of the preferences, and the titles, tags, properties, lines and files. */
  public static Set<String> of(SessionState state) {
    Set<String> words = new TreeSet<>(ofPreferences(state.preferences()));
    for (FileOutline file : state.content().listedFiles()) {
      for (EntryInfo entry : file.entries()) {
        words.add(entry.title());
        words.addAll(entry.ownTags());
      }
      var document = file.file().document();
      var source = document.source();
      for (NodeProperty property : Trees.all(document, NodeProperty.class)) {
        property.name(source).map(source::text).ifPresent(words::add);
        property.value().map(source::text).ifPresent(words::add);
      }
      source.text().lines().map(String::strip).forEach(words::add);
    }
    for (Path file : state.content().files().keySet()) {
      words.add(file.toString());
      words.add(file.getFileName().toString());
      words.add(file.getParent().getFileName().toString());
    }
    // Numbers, marks and the like are in any text.
    words.removeIf(word -> !Pattern.compile("\\p{L}{3}").matcher(word).find());
    return words;
  }

  /** The names that the preferences give, and the paths in them. */
  public static Set<String> ofPreferences(Preferences preferences) {
    Set<String> words = new TreeSet<>();
    preferences
        .todo()
        .sequences()
        .forEach(sequence -> {
          words.addAll(sequence.active());
          words.addAll(sequence.done());
        });
    words.addAll(preferences.tags().persistent());
    preferences.tags().groups().forEach(group -> words.addAll(group.tags()));
    for (TypedProperty property : preferences.properties()) {
      words.add(property.key());
      words.add(property.label());
      words.addAll(property.values());
    }
    for (ViewPreferences view : preferences.views()) {
      words.add(view.name());
      view.blocks()
          .forEach(block -> {
            words.add(block.title());
            words.add(block.query());
          });
    }
    for (CapturePreferences.Template template : preferences.capture().templates()) {
      words.add(template.name());
    }
    for (WorkspacePreferences.Area area : preferences.workspace().areas()) {
      words.add(area.name());
    }
    preferences.reminders().forEach(reminder -> words.add(reminder.query()));
    preferences.log().intoDrawer().ifPresent(words::add);
    words.add(preferences.git().commitMessage());
    words.add(preferences.git().repository());
    words.add(preferences.ical().output());
    words.add(preferences.ical().include());
    for (String root : preferences.workspace().roots()) {
      StreamSupport.stream(Path.of(root).spliterator(), false)
          .map(Path::toString)
          .filter(part -> part.length() > 2)
          .reduce((_, last) -> last)
          .ifPresent(words::add);
    }
    words.remove("");
    return words;
  }
}
