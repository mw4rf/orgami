package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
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
import orgami.app.session.FilesOnDisk;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.notes.Notes;

/** The tags of the sidebar as groups with their tags under them. */
@ExtendWith(HeadlessFx.class)
class TagTreeTest {
  private static final String ONE =
      """
      #+TAGS: [ work : lab office ] [ plants : tree herb ] [ herb : sage oak ]
      #+TAGS: [ unused : nobody ] [ self : self other ]
      * In the group itself :work:
      ** With one of its tags too :lab:office:
      * One tag :lab:
      * In two groups :oak:
      * Free :alone:
      * Not in a group that contains itself :other:
      * With a tag that is only in the other file :far:
      """;

  @TempDir private Path directory;
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.write("one.org", ONE);
    files.write("two.org", "#+TAGS: [ work : far ] [ tree : oak ]\n* Sage :sage:\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private SidebarModel model(String settings) {
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
    var session = files.open();
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
    return SidebarModel.of(
        state,
        FilesOnDisk.look(state, Set.of()),
        SidebarOrders.DEFAULT,
        Notes::title,
        Messages.load(Language.ENGLISH));
  }

  /** Returns the lines of the tags, each with two spaces before it for each group it is under. */
  private static List<String> lines(SidebarModel model, String... toggled) {
    List<Row> rows = model.rows(Set.of(toggled));
    return rows.stream()
        .skip(rows.stream().map(Row::key).toList().indexOf(Section.TAGS) + 1)
        .map(row -> "  ".repeat(row.depth()) + row.label() + " " + row.count())
        .toList();
  }

  private static final String[] ALL = {
    "tag:plants", "tag:plants/herb", "tag:plants/tree", "tag:work"
  };

  @Test
  void aGroupHasItsTagsUnderIt() {
    SidebarModel model = model("");

    // What is in a group is seen once the group is opened.
    assertEquals(List.of("alone 1", "other 1", "plants 2", "work 4"), lines(model));
    assertEquals(
        List.of(
            "alone 1",
            "other 1",
            "plants 2",
            "  herb 2",
            "    oak 1",
            "    sage 1",
            "  tree 1",
            "    oak 1",
            "work 4",
            "  far 1",
            "  lab 2",
            "  office 1"),
        lines(model, ALL));
    // The two lines of the same tag open, close and keep the cursor for themselves.
    assertEquals(
        2,
        model.keys().stream()
            .filter(key -> key instanceof SidebarItem.Tag(String name, _) && name.equals("oak"))
            .map(SidebarItem.Key::id)
            .distinct()
            .count());
  }

  @Test
  void withoutTheSearchForGroupsAGroupCountsItsOwnTagAlone() {
    List<String> lines = lines(model("[tags]\ngroup_search = false\n"), ALL);

    assertTrue(lines.contains("work 2"), lines::toString);
    assertTrue(lines.contains("plants 0"), lines::toString);
    assertTrue(lines.contains("    oak 1"), lines::toString);
  }

  @Test
  void theGroupsOfThePreferencesAreGroupsToo() {
    List<String> lines =
        lines(model("[[tags.group]]\nparent = \"people\"\ntags = [\"alone\"]\n"), "tag:people");

    assertEquals(List.of("other 1", "people 1", "  alone 1", "plants 2", "work 4"), lines);
  }

  /** Each group holds the next one twice, so that the last tag has a million lines. */
  @Test
  void groupsThatHoldOneAnotherDoNotFillTheList() {
    StringBuilder text = new StringBuilder("#+TAGS:");
    for (int i = 0; i < 20; i++) {
      text.append(
          " [ a%1$d : b%1$d c%1$d ] [ b%1$d : a%2$d ] [ c%1$d : a%2$d ]".formatted(i, i + 1));
    }
    files.write("two.org", text + "\n* Last :a20:\n");

    int keys = model("").keys().size();
    assertTrue(keys > 1_000 && keys < 10_000, "" + keys);
  }

  @Test
  void theTagsOfTheMostEntriesMayBeFirstInEachGroup() {
    SidebarModel model = model("[ui.sidebar]\ncategories_order = \"count\"\n");
    // Those with as many are by name.
    assertEquals(List.of("work 4", "plants 2", "alone 1", "other 1"), lines(model));
    assertEquals(
        List.of("work", "plants", "alone", "other"),
        lines(model("[ui.sidebar]\ncategories_order = \"count\"\nshow_counts = false\n")).stream()
            .map(String::strip)
            .toList());
  }
}
