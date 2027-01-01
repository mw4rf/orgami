package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.FilesOnDisk;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.Facet;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.SidebarPreferences.Group;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.Views;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.text.SourceText;

@ExtendWith(HeadlessFx.class)
class SidebarModelTest {
  private final Messages messages = Messages.load(Language.ENGLISH);
  @TempDir private Path directory;
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private SessionState state() {
    var session = files.open();
    return HeadlessFx.call(() -> session.stateProperty().get());
  }

  private static SidebarModel of(SessionState state, Messages messages) {
    return SidebarModel.of(
        state, FilesOnDisk.look(state, Set.of()), SidebarOrders.DEFAULT, Notes::title, messages);
  }

  private static SidebarItem section(SidebarModel model, Section section) {
    return model.sections().stream()
        .filter(item -> item.key() == section)
        .findFirst()
        .orElseThrow();
  }

  private static List<String> labels(SidebarItem item) {
    return item.children().stream().map(SidebarItem::label).toList();
  }

  /** The expected numbers come from the engine, on files read without the session. */
  @Test
  void viewsCategoriesAndTagsHaveTheCountsOfTheEngine() {
    files.withDemo();
    SidebarModel model = of(state(), messages);

    Preferences preferences =
        new PreferencesReader().read(files.read(files.preferencesFile())).preferences();
    FileIndex index =
        FileIndex.of(
            new SettingsReader(preferences)
                .read(files.demo(), SourceText.of(files.read(files.demo()))));
    List<FileOutline> outlines = List.of(index.outline());
    ViewEvaluator evaluator =
        new ViewEvaluator(preferences, WorkspaceAgenda.of(outlines, preferences.agenda()));
    int total = 0;
    List<SidebarItem> views = section(model, Section.VIEWS).children();
    List<ViewPreferences> wanted = Views.of(preferences);
    assertEquals(wanted.size(), views.size());
    for (int i = 0; i < wanted.size(); i++) {
      Set<EntryInfo> entries = new HashSet<>();
      evaluator.evaluate(wanted.get(i), outlines, files.today).blocks().stream()
          .flatMap(block -> block.groups().stream())
          .flatMap(group -> group.rows().stream())
          .forEach(row -> entries.add(row.entry()));
      assertEquals(new SidebarItem.View(wanted.get(i).name()), views.get(i).key());
      assertEquals("" + entries.size(), views.get(i).count(), wanted.get(i).name());
      total += entries.size();
    }
    assertTrue(total > 10, "" + total);

    for (Section section : List.of(Section.CATEGORIES, Section.TAGS)) {
      Facet facet = section == Section.TAGS ? Facet.TAG : Facet.CATEGORY;
      var counts = WorkspaceIndex.of(List.of(index)).counts(facet);
      assertTrue(counts.size() > 1);
      assertEquals(counts.size(), section(model, section).children().size());
      section(model, section)
          .children()
          .forEach(item -> assertEquals("" + counts.get(item.label()), item.count()));
    }
  }

  @Test
  void withTheDefaultPreferencesOnlyTheBuiltInViewsAppear() {
    files.write("a.org", "* TODO A\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    SessionState state = state();

    assertEquals(
        List.of("Today", "Upcoming", "Deadlines", "Stuck Projects"),
        labels(section(of(state, messages), Section.VIEWS)));
    assertEquals(
        List.of("Aujourd’hui", "À venir", "Échéances", "Projets à l’arrêt"),
        labels(section(of(state, Messages.load(Language.FRENCH)), Section.VIEWS)));
  }

  /** A view of the user has the name that he gave it, in any language. */
  @Test
  void theViewsOfTheUserAreNotTranslated() {
    files.withDemo();
    assertEquals(
        List.of(
            "Aujourd’hui",
            "À venir",
            "Deadlines",
            "Projets à l’arrêt",
            "Hearings",
            "Waiting",
            "To bill"),
        labels(section(of(state(), Messages.load(Language.FRENCH)), Section.VIEWS)));
  }

  @Test
  void filesAreUnderTheirAreaThenTheirDirectories() {
    files.withDemo();
    files.write("agenda/deep/er/b.org", "* B\n");
    files.write("notes/n.org", "* N\n");
    files.write("other/o.org", "* O\n");
    files.write("top.org", "* T\n");
    files.write("agenda/old.org_archive", "* Old\n");
    SidebarItem tree = section(of(state(), messages), Section.FILES);

    assertEquals(List.of("Agenda", "Notes", "other", "top.org"), labels(tree));
    SidebarItem agenda = tree.children().getFirst();
    assertEquals(List.of("deep", "demo.org", "old.org_archive"), labels(agenda));
    assertEquals(
        new SidebarItem.OrgFile(files.root().resolve("agenda/old.org_archive"), false),
        agenda.children().getLast().key());
    assertEquals(List.of("er"), labels(agenda.children().getFirst()));
  }

  @Test
  void anAccentDoesNotChangeTheOrder() {
    files.write("a.org", "* A :visio:Zone:écrit:dossier:\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    assertEquals(
        List.of("dossier", "écrit", "visio", "Zone"),
        labels(section(of(state(), messages), Section.TAGS)));
  }

  @Test
  void aClosedGroupHidesItsLinesAndADirectoryIsClosedAtFirst() {
    files.withDemo();
    files.write("agenda/deep/b.org", "* B\n");
    SidebarModel model = of(state(), messages);

    List<String> open = model.rows(Set.of()).stream().map(Row::label).toList();
    assertTrue(open.containsAll(List.of("Files", "Agenda", "deep", "demo.org", "Hearings")));
    assertFalse(open.contains("b.org"));

    String deep = new SidebarItem.Directory(files.root().resolve("agenda/deep")).id();
    List<Row> rows = model.rows(Set.of(Section.VIEWS.id(), deep));
    List<String> labels = rows.stream().map(Row::label).toList();
    assertTrue(labels.contains("b.org"));
    assertTrue(labels.contains("Views"));
    assertFalse(labels.contains("Hearings"));
    assertEquals(2, rows.get(labels.indexOf("b.org")).depth());
  }

  @Test
  void aFolderThatIsMissingIsInTheTree() {
    files.write("a.org", "* A\n");
    Path missing = directory.resolve("missing");
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + ", "
            + TestWorkspace.quoted(missing)
            + "]\n");
    SidebarItem tree = section(of(state(), messages), Section.FILES);

    assertEquals(
        new SidebarItem.BadFolder(missing, Section.FILES), tree.children().getFirst().key());
    assertEquals(List.of("a.org"), labels(tree.children().get(1)));
  }

  // --- Notes -----------------------------------------------------------------

  /** Returns the lines under one with their counts, those of the last level between brackets. */
  private static String text(SidebarItem item) {
    return item.label()
        + (item.count().isEmpty() ? "" : " " + item.count())
        + (item.children().isEmpty()
            ? ""
            : item.children().stream().map(SidebarModelTest::text).toList());
  }

  private String notes(String settings, String... roots) {
    String all =
        roots.length == 0
            ? TestWorkspace.quoted(files.root())
            : Stream.of(roots)
                .map(root -> TestWorkspace.quoted(files.root().resolve(root)))
                .collect(Collectors.joining(", "));
    files.preferences(settings + "\n[workspace]\nroots = [" + all + "]\n");
    return text(section(of(state(), messages), Section.NOTES));
  }

  private void folder(String name) {
    try {
      Files.createDirectories(files.root().resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Test
  void theNotesAreInTheirFoldersAndDaysUnderOneLine() {
    files.write("notes/b.org", "#+title: Zinc\n");
    files.write("notes/plants/trees/a.org", "#+title: Ash\n");
    files.write("notes/plants/b.org", "#+title: Éclair\n");
    files.write("notes/days/2026-12-01.org", "One.\n");
    files.write("journal/2026-W49.org", "Week.\n");
    files.write("other/x.org", "* X\n");
    folder("notes/ideas/new");
    folder("notes/.hidden/x");
    String settings =
        "[notes.daily]\ndirectory = \"notes/days\"\n[notes.weekly]\nmode = \"file\"\n";
    assertEquals(
        "Notes[Daily Notes 1[2026-12-01], Weekly Notes 1[2026-W49], "
            + "ideas 0[new 0], plants 2[trees 1[Ash], Éclair], Zinc]",
        notes(settings));

    SidebarModel model = of(state(), messages);
    List<String> open = model.rows(Set.of()).stream().map(Row::label).toList();
    assertTrue(open.containsAll(List.of("Daily Notes", "ideas", "plants", "Zinc")));
    assertFalse(open.contains("2026-12-01"));
    assertFalse(open.contains("Éclair"));

    assertEquals(
        "Notes[2026-12-01, 2026-W49, Ash, Éclair, Zinc]",
        notes(settings + "[ui.sidebar]\nnotes = \"flat\"\n"));
  }

  /** The folder may be open among the files and closed among the notes. */
  @Test
  void aFolderOfNotesIsNotTheOneOfTheFiles() {
    files.write("notes/deep/a.org", "One.\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    List<String> ids =
        of(state(), messages).rows(Set.of()).stream().map(row -> row.key().id()).toList();
    assertEquals(ids.size(), Set.copyOf(ids).size());
  }

  @Test
  void eachOfSeveralFoldersOfNotesHasALine() {
    files.write("a/notes/x.org", "One.\n");
    files.write("a/work/notes/y.org", "Two.\n");
    files.write("b/notes/z.org", "Three.\n");
    String several = "[notes]\nroots = [\"notes\", \"work/notes\"]\n";
    assertEquals("Notes[notes 1[x], work/notes 1[y]]", notes(several, "a"));
    assertEquals("Notes[a/notes 1[x], a/work/notes 1[y], b/notes 1[z]]", notes(several, "a", "b"));
    assertEquals("Notes[z]", notes(several, "b"));
  }

  /** The permissions of a folder do nothing for root, and Windows has others. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aFolderOfNotesThatCannotBeReadIsNamed() throws IOException {
    files.write("notes/a.org", "One.\n");
    files.write("notes/locked/b.org", "Two.\n");
    Path locked = files.root().resolve("notes/locked");
    var before = Files.getPosixFilePermissions(locked);
    Files.setPosixFilePermissions(locked, Set.of());
    try {
      assumeFalse(Files.isReadable(locked));
      files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
      SidebarItem notes = section(of(state(), messages), Section.NOTES);
      assertEquals(
          new SidebarItem.BadFolder(locked, Section.NOTES), notes.children().getFirst().key());
      assertTrue(labels(notes).contains("a"));
    } finally {
      Files.setPosixFilePermissions(locked, before);
    }
  }

  // --- The groups ------------------------------------------------------------

  private List<SidebarItem.Key> groups(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    SessionState state = state();
    KeptPlaces.Place place =
        new KeptPlaces.Place(files.root().resolve("notes/a.org"), KeptPlaces.Opening.EDITOR);
    return of(state, messages)
        .with(
            KeptPlaces.NONE.pin(place).opened(place),
            CalendarLines.NONE,
            state,
            Notes::title,
            messages)
        .sections()
        .stream()
        .map(SidebarItem::key)
        .toList();
  }

  @Test
  void theGroupsAreThoseOfThePreferencesInTheirOrder() {
    files.write("notes/a.org", "* One :garden:\n");
    assertEquals(
        List.of(
            Section.VIEWS,
            Section.PINNED,
            Section.RECENT,
            Section.FILES,
            Section.NOTES,
            Section.CATEGORIES,
            Section.TAGS),
        groups(""));
    assertEquals(
        List.of(Section.TAGS, Section.RECENT, Section.NOTES),
        groups("[ui.sidebar]\ngroups = [\"tags\", \"recent\", \"notes\"]\n"));
    // Nothing makes its lines yet.
    assertEquals(
        List.of(Section.TAGS), groups("[ui.sidebar]\ngroups = [\"calendars\", \"tags\"]\n"));
    assertEquals(List.of(), groups("[ui.sidebar]\ngroups = []\n"));
  }

  /** Nothing is looked for on the disk for a group that is not shown. */
  @Test
  void aGroupThatIsLeftOutCostsNothing() {
    files.write("notes/a.org", "One.\n");
    groups("");
    assertFalse(FilesOnDisk.look(state(), Set.of()).noteFolders().isEmpty());
    groups("[ui.sidebar]\ngroups = [\"files\"]\n");
    assertTrue(FilesOnDisk.look(state(), Set.of()).noteFolders().isEmpty());
    SidebarOrders byTime = SidebarOrders.DEFAULT.withNotes(SidebarOrder.CHANGED);
    assertEquals(Set.of(FilesOnDisk.Time.CHANGED), byTime.times(List.of(Group.NOTES)));
    assertEquals(Set.of(), byTime.times(List.of(Group.FILES)));
    assertEquals(
        Set.of(FilesOnDisk.Time.CHANGED, FilesOnDisk.Time.MADE),
        byTime.withFiles(SidebarOrder.MADE).times(List.of(Group.FILES, Group.NOTES)));
  }

  // --- The order -------------------------------------------------------------

  private List<String> notes(SidebarOrder order, FilesOnDisk disk) {
    return labels(
        section(
            SidebarModel.of(
                state(), disk, SidebarOrders.DEFAULT.withNotes(order), Notes::title, messages),
            Section.NOTES));
  }

  /** The name is not the title, and the two times are not taken for each other. */
  @Test
  void theNotesAreByNameAndByWhenTheyWereMade() {
    Path one = files.write("notes/1.org", "#+title: Cedar\n");
    Path two = files.write("notes/É2.org", "#+title: Ash\n");
    Path three = files.write("notes/f3.org", "#+title: Birch\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    Instant start = Instant.ofEpochSecond(1_000);
    FilesOnDisk disk =
        new FilesOnDisk(
            Set.of(),
            Map.of(
                FilesOnDisk.Time.MADE,
                Map.of(two, start.plusSeconds(2), three, start.plusSeconds(1)),
                FilesOnDisk.Time.CHANGED,
                Map.of(one, start, two, start, three, start.plusSeconds(9))));
    assertEquals(List.of("Cedar", "Ash", "Birch"), notes(SidebarOrder.NAME, disk));
    assertEquals(List.of("Birch", "Ash", "Cedar"), notes(SidebarOrder.NAME_DESCENDING, disk));
    // Without a time it is the oldest.
    assertEquals(List.of("Cedar", "Birch", "Ash"), notes(SidebarOrder.MADE, disk));
    assertEquals(List.of("Ash", "Birch", "Cedar"), notes(SidebarOrder.MADE_DESCENDING, disk));
    assertEquals(List.of("Ash", "Cedar", "Birch"), notes(SidebarOrder.CHANGED, disk));
  }

  /** Where the system does not tell when a file was made, the two times are one. */
  @Test
  void theTimesAreThoseOfTheDiskAndOnlyIfTheyAreAskedFor() throws IOException {
    Path file = files.write("notes/a.org", "One.\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2040-01-02T03:04:05Z")));
    SessionState state = state();
    BasicFileAttributes there = Files.readAttributes(file, BasicFileAttributes.class);

    FilesOnDisk disk = FilesOnDisk.look(state, EnumSet.allOf(FilesOnDisk.Time.class));
    assertEquals(Map.of(file, there.creationTime().toInstant()), disk.times(FilesOnDisk.Time.MADE));
    assertEquals(
        Map.of(file, there.lastModifiedTime().toInstant()), disk.times(FilesOnDisk.Time.CHANGED));
    assertEquals(
        Map.of(),
        FilesOnDisk.look(state, Set.of(FilesOnDisk.Time.MADE)).times(FilesOnDisk.Time.CHANGED));
  }
}
