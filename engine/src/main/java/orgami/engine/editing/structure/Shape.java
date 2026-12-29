package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.tree.Document;

/**
 * The parts of a text that a command must leave, whatever their order inside an entry.
 *
 * @param entries for each entry its headline, planning line and properties
 * @param bodies for the text before the first headline and each entry, its drawers, blocks, keyword
 *     lines and delimiters without the other half
 */
record Shape(List<EntryOutline> entries, List<BodyOutline> bodies) {
  private static final BodyOutline NONE =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  static Shape of(Document document) {
    DocumentOutline outline = DocumentOutline.of(document);
    List<EntryOutline> entries =
        outline.entries().stream()
            .map(entry -> entry.withBody(NONE.withProperties(entry.body().properties())))
            .toList();
    List<BodyOutline> bodies =
        Stream.concat(
                Stream.of(outline.zerothSection()),
                outline.entries().stream().map(EntryOutline::body))
            .map(Shape::sorted)
            .toList();
    return new Shape(entries, bodies);
  }

  /** Returns the shape with one drawer more in a body: 0 is that before the first headline. */
  Shape withDrawer(int body, String name) {
    List<BodyOutline> changed = new ArrayList<>(bodies);
    List<String> drawers = new ArrayList<>(bodies.get(body).drawers());
    drawers.add(name);
    changed.set(body, bodies.get(body).withDrawers(drawers.stream().sorted().toList()));
    return new Shape(entries, changed);
  }

  /** Returns whether the levels, the drawers and the blocks are the same, whatever the texts. */
  boolean hasSameFrame(Shape other) {
    return levels().equals(other.levels())
        && bodies.size() == other.bodies.size()
        && Stream.iterate(0, i -> i + 1)
            .limit(bodies.size())
            .allMatch(i ->
                bodies.get(i).drawers().equals(other.bodies.get(i).drawers())
                    && bodies.get(i).blocks().equals(other.bodies.get(i).blocks())
                    && bodies.get(i).unbalanced().equals(other.bodies.get(i).unbalanced())
                    && bodies.get(i).properties().size()
                        == other.bodies.get(i).properties().size());
  }

  private List<Integer> levels() {
    return entries.stream().map(EntryOutline::level).toList();
  }

  private static BodyOutline sorted(BodyOutline body) {
    return new BodyOutline(
        body.properties(),
        body.drawers().stream().sorted().toList(),
        body.blocks().stream().sorted().toList(),
        body.keywords().stream().sorted((a, b) -> a.toString().compareTo(b.toString())).toList(),
        body.unbalanced().stream().sorted().toList());
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Shape[entries=" + entries.size() + "]";
  }
}
