package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.Facet;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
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
    SidebarModel model = SidebarModel.of(state(), messages);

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
        List.of("Today", "Upcoming", "Deadlines"),
        labels(section(SidebarModel.of(state, messages), Section.VIEWS)));
    assertEquals(
        List.of("Aujourd’hui", "À venir", "Échéances"),
        labels(section(SidebarModel.of(state, Messages.load(Language.FRENCH)), Section.VIEWS)));
  }

  /** A view of the user has the name that he gave it, in any language. */
  @Test
  void theViewsOfTheUserAreNotTranslated() {
    files.withDemo();
    assertEquals(
        List.of("Aujourd’hui", "À venir", "Deadlines", "Hearings", "Waiting", "To bill"),
        labels(section(SidebarModel.of(state(), Messages.load(Language.FRENCH)), Section.VIEWS)));
  }

  @Test
  void filesAreUnderTheirAreaThenTheirDirectories() {
    files.withDemo();
    files.write("agenda/deep/er/b.org", "* B\n");
    files.write("notes/n.org", "* N\n");
    files.write("other/o.org", "* O\n");
    files.write("top.org", "* T\n");
    files.write("agenda/old.org_archive", "* Old\n");
    SidebarItem tree = section(SidebarModel.of(state(), messages), Section.FILES);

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
        labels(section(SidebarModel.of(state(), messages), Section.TAGS)));
  }

  @Test
  void aClosedGroupHidesItsLinesAndADirectoryIsClosedAtFirst() {
    files.withDemo();
    files.write("agenda/deep/b.org", "* B\n");
    SidebarModel model = SidebarModel.of(state(), messages);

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
    SidebarItem tree = section(SidebarModel.of(state(), messages), Section.FILES);

    assertEquals(new SidebarItem.BadFolder(missing), tree.children().getFirst().key());
    assertEquals(List.of("a.org"), labels(tree.children().get(1)));
  }
}
