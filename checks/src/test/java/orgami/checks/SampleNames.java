package orgami.checks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.CapturePreferences.Target;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.preferences.TagPreferences;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.Block;
import orgami.engine.preferences.ViewPreferences.PropertyGroup;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Trees;

/**
 * The names that the user of a sample chose, read from its files by orgami's own readers. No name
 * is written in the tests.
 *
 * <p>A name keeps the rank of its first appearance among those of its kind, so that a finding can
 * say which one it is without showing it.
 */
final class SampleNames {
  private final Map<String, Set<String>> byKind = new LinkedHashMap<>();
  private final String sample;
  private final boolean isPublic;

  /** Names that are not to be added. */
  private final Set<String> known;

  private SampleNames(String sample, boolean isPublic, Set<String> known) {
    this.sample = sample;
    this.isPublic = isPublic;
    this.known = known;
  }

  /**
   * Returns the names of a preferences file. They may be shown.
   *
   * @throws IllegalStateException if the file has a problem, since its names would be missing
   */
  static List<SampleName> ofPreferences(String sample, Path file) throws IOException {
    SampleNames names = new SampleNames(sample, true, Set.of());
    names.add(preferences(file));
    return names.all();
  }

  /**
   * Returns the names of Org files, read under a preferences file, without those of these
   * preferences.
   *
   * @param isPublic whether a message may show them: never for the demo file
   */
  static List<SampleName> ofOrgFiles(
      String sample, Path preferences, List<Path> files, boolean isPublic) throws IOException {
    Set<String> known =
        ofPreferences(sample, preferences).stream()
            .map(SampleName::text)
            .collect(Collectors.toSet());
    SampleNames names = new SampleNames(sample, isPublic, known);
    SettingsReader reader = new SettingsReader(preferences(preferences));
    for (Path file : files) {
      if (!(Utf8.decode(Files.readAllBytes(file)) instanceof Utf8.Decoded.Valid(var text))) {
        throw new IllegalStateException("not valid UTF-8: " + file);
      }
      names.add(reader.read(file, text));
    }
    return names.all();
  }

  private static Preferences preferences(Path file) throws IOException {
    PreferencesResult result = new PreferencesReader().read(Files.readAllBytes(file));
    // A key that this version does not use hides no name; an unknown one might.
    if (!result.problems().stream()
        .allMatch(problem -> problem.severity() == PreferenceProblem.Severity.NOTE)) {
      throw new IllegalStateException(file + ": " + result.problems().size() + " problems");
    }
    return result.preferences();
  }

  private List<SampleName> all() {
    List<SampleName> all = new ArrayList<>();
    byKind.forEach((kind, texts) -> {
      int position = 0;
      for (String text : texts) {
        all.add(new SampleName(kind, ++position, sample, text, isPublic));
      }
    });
    return List.copyOf(all);
  }

  private void add(String kind, String name) {
    if (!name.isBlank() && !known.contains(name.strip())) {
      byKind.computeIfAbsent(kind, _ -> new LinkedHashSet<>()).add(name.strip());
    }
  }

  private void add(String kind, Iterable<String> names) {
    names.forEach(name -> add(kind, name));
  }

  private void add(Preferences preferences) {
    preferences
        .todo()
        .sequences()
        .forEach(sequence -> {
          add("keyword", sequence.active());
          add("keyword", sequence.done());
        });
    add("keyword", preferences.todo().keywords().keySet());
    for (Keyword keyword : preferences.todo().keywords().values()) {
      keyword.key().ifPresent(key -> add("key of a keyword", key));
      add("property key", keyword.requires());
    }
    add(preferences.tags());
    preferences.properties().forEach(this::add);
    preferences.views().forEach(this::add);
    preferences.capture().templates().forEach(this::add);
    add(preferences.workspace());

    preferences.log().intoDrawer().ifPresent(drawer -> add("drawer", drawer));
    if (preferences.log().clockIntoDrawer() instanceof ClockDrawer.Named(String drawer)) {
      add("drawer", drawer);
    }
    preferences.notes().roots().forEach(this::addPath);
    addPath(preferences.notes().daily().directory());
    addPath(preferences.notes().daily().datetreeFile());
    for (NotePeriod period : NotePeriod.values()) {
      addPath(preferences.notes().of(period).directory());
      addPath(preferences.notes().of(period).datetreeFile());
    }
    addPath(preferences.git().repository());
    addPath(preferences.ical().output());
    preferences.reminders().forEach(reminder -> add("query", reminder.query()));
    add("query", preferences.ical().include());
  }

  private void add(TagPreferences tags) {
    add("tag", tags.persistent());
    add("tag", tags.excludeFromInheritance());
    tags.groups().forEach(group -> add("tag", group.tags()));
    add("tag", tags.keys().keySet());
    add("tag", tags.colors().keySet());
    add("key of a tag", tags.keys().values());
  }

  private void add(TypedProperty property) {
    add("property key", property.key());
    add("property label", property.label());
    add("property value", property.values());
  }

  private void add(ViewPreferences view) {
    add("view name", view.name());
    view.key().ifPresent(key -> add("key of a view", key));
    for (Block block : view.blocks()) {
      add("block title", block.title());
      add("query", block.query());
      add("property key", block.columns());
      block.sum().ifPresent(key -> add("property key", key));
      if (block.groupBy() instanceof PropertyGroup(String key)) {
        add("property key", key);
      }
    }
  }

  private void add(Template template) {
    add("template name", template.name());
    template.key().ifPresent(key -> add("key of a template", key));
    template.keyword().ifPresent(keyword -> add("keyword", keyword));
    add("tag", template.tags());
    add("property key", template.properties().keySet());
    switch (template.target()) {
      case Target.InFile(String path, List<String> outline) -> {
        addPath(path);
        add("heading of a target", outline);
      }
      case Target.InDateTree(String path, List<String> outline) -> {
        addPath(path);
        add("heading of a target", outline);
      }
      case Target.UnderSelected(), Target.Asked() -> {}
    }
  }

  private void add(WorkspacePreferences workspace) {
    workspace.roots().forEach(this::addPath);
    workspace.archives().forEach(this::addPath);
    for (WorkspacePreferences.Area area : workspace.areas()) {
      add("area name", area.name());
      area.paths().forEach(this::addPath);
    }
  }

  /** Adds the folders and the file of a path or of a pattern, without the wildcards. */
  private void addPath(String path) {
    for (String part : path.split("/")) {
      if (part.startsWith("*.")) {
        add("file extension", part.substring(2));
      } else if (!part.matches("[~.*]*")) {
        add("file or folder", part);
      }
    }
  }

  private void add(OrgFile file) {
    Document document = file.document();
    SourceText source = document.source();
    Settings settings = file.settings();
    add("keyword", settings.keywords().words());
    add("tag", settings.tags().fileTags());
    settings.tags().offered().forEach(offered -> add("tag", offered.tag()));
    settings.tags().groups().forEach(group -> add("tag", group.tags()));
    settings.category().ifPresent(category -> add("category", category));
    add("property key", settings.propertyDefaults().keySet());
    settings.properties().forEach(this::add);
    add("link abbreviation", settings.linkAbbreviations().keySet());

    for (EntryInfo entry : FileOutline.of(file).entries()) {
      add("tag", entry.ownTags());
    }
    for (NodeProperty property : Trees.all(document, NodeProperty.class)) {
      property
          .name(source)
          .map(source::text)
          .ifPresent(name -> {
            add("property key", name);
            Optional<String> value = property.value().map(source::text);
            if (name.equalsIgnoreCase("CATEGORY")) {
              value.ifPresent(category -> add("category", category));
            } else if (name.equalsIgnoreCase("CUSTOM_ID")) {
              value.ifPresent(identifier -> add("custom identifier", identifier));
            }
          });
    }
    for (Drawer drawer : Trees.all(document, Drawer.class)) {
      drawer.name().map(source::text).ifPresent(name -> add("drawer", name));
    }
    for (KeywordLine line : Trees.all(document, KeywordLine.class)) {
      if (line.key().map(source::text).filter("NAME"::equalsIgnoreCase).isPresent()) {
        line.value().map(source::text).ifPresent(name -> add("element name", name));
      }
    }
    InlineParser.all(source, new Span(0, source.length())).stream()
        .filter(Link.class::isInstance)
        .map(Link.class::cast)
        .filter(link -> link.kind() == Link.Kind.FILE)
        .forEach(link -> addPath(link.pathText(source)));
  }

  /** Returns every Org file below a directory, in order. */
  static List<Path> orgFiles(Path directory) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      return files.filter(file -> file.toString().matches(".*\\.org(_archive)?")).sorted().toList();
    }
  }
}
