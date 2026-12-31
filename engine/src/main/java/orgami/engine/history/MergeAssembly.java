package orgami.engine.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.ContentRefused;
import orgami.engine.history.EntryMerge.Defect;
import orgami.engine.history.EntryMerge.Resolution;
import orgami.engine.history.EntryMerge.Resolved;
import orgami.engine.history.MergeText.Taken;
import orgami.engine.history.MergeTree.Node;
import orgami.engine.history.MergeTree.Origin;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Tiling;

/** Makes the text of a merge from its entries and the choices, and checks it. Immutable. */
final class MergeAssembly {
  private final MergeTree tree;
  private final Function<String, Document> parser;

  /**
   * @param parser reads a text of the file with the settings that are in it
   */
  MergeAssembly(MergeTree tree, Function<String, Document> parser) {
    this.tree = tree;
    this.parser = parser;
  }

  MergeTree tree() {
    return tree;
  }

  /**
   * @param choices one that is offered for each conflict
   */
  Resolution assemble(Map<Integer, Choice> choices) {
    Writing writing = new Writing(choices);
    writing.write();
    String text = writing.text.toString();
    return defect(text, writing)
        .<Resolution>map(ContentRefused::new)
        .orElseGet(() -> new Resolved(text));
  }

  /**
   * The checks of content that the gate of {@code store} makes on a whole text (plan/SAFETY.md §4:
   * G2, G5 and the identifiers of G7). The gate itself needs the plan of an edit.
   */
  private Optional<Defect> defect(String text, Writing writing) {
    if (Utf8.firstUnpairedSurrogate(text).isPresent()) {
      return Optional.of(Defect.NOT_ENCODABLE);
    }
    Document document = parser.apply(text);
    if (document.source().lineEndings().style() == LineEndings.Style.MIXED
        && !isMixed(Origin.MINE)
        && !isMixed(Origin.THEIRS)) {
      return Optional.of(Defect.LINE_ENDINGS);
    }
    if (writing.isIncomplete()
        || Tiling.firstDefect(document).isPresent()
        || !isReadAs(document, writing.written)) {
      return Optional.of(Defect.STRUCTURE);
    }
    return tree.repeatedIdentifiers().containsAll(MergeTree.repeatedIdentifiers(document))
        ? Optional.empty()
        : Optional.of(Defect.SAME_IDENTIFIER);
  }

  private boolean isMixed(Origin origin) {
    return tree.side(origin).source().lineEndings().style() == LineEndings.Style.MIXED;
  }

  private static boolean isReadAs(Document document, List<Written> written) {
    Side read = new Side(document);
    if (read.count() != written.size()) {
      return false;
    }
    for (int i = 0; i < written.size(); i++) {
      Written one = written.get(i);
      if (!read.own(i).equals(one.span()) || read.parent(i) != one.parent()) {
        return false;
      }
    }
    return true;
  }

  /**
   * An entry of the result.
   *
   * @param parent the place of its parent in the result, or {@link EntryPairs#TOP}
   */
  private record Written(Span span, int parent) {}

  /**
   * Where the entries in an entry are written.
   *
   * @param at the place of the entry in the result
   * @param shifted whether it has other stars than on its side
   */
  private record Parent(int at, int level, boolean shifted) {}

  private final class Writing {
    private final Map<Integer, Choice> choices;
    private final Map<Node, List<Node>> children = new IdentityHashMap<>();
    private final StringBuilder text = new StringBuilder();
    private final List<Written> written = new ArrayList<>();

    /** How many entries must be written, and how many were. */
    private int alive;

    private int reached;

    Writing(Map<Integer, Choice> choices) {
      this.choices = new HashMap<>(choices);
      place();
    }

    private Optional<Choice> choice(Node node) {
      return node.conflict().isPresent()
          ? Optional.of(choices.get(node.conflict().getAsInt()))
          : Optional.empty();
    }

    /** Which side something of an entry is from. */
    private Origin origin(Node node, Taken taken) {
      return switch (taken) {
        case SAME, MINE, ALIKE -> Origin.MINE;
        case THEIRS -> Origin.THEIRS;
        case CONFLICT -> choice(node).orElseThrow() == Choice.THEIRS ? Origin.THEIRS : Origin.MINE;
      };
    }

    private boolean isAlive(Node node) {
      if (node.keeper().isEmpty()) {
        return node.isIn(Origin.MINE) || node.isIn(Origin.THEIRS);
      }
      Optional<Choice> choice =
          node.follows().isPresent()
              ? Optional.of(choices.get(node.follows().getAsInt()))
              : choice(node);
      Choice kept = node.keeper().get() == Origin.MINE ? Choice.MINE : Choice.THEIRS;
      return choice.equals(Optional.of(kept));
    }

    // The place of each entry.

    private void place() {
      List<Node> lost = new ArrayList<>();
      Side mine = tree.side(Origin.MINE);
      for (int entry = 0; entry < mine.count(); entry++) {
        Node node = tree.node(Origin.MINE, entry);
        if (isAlive(node) && origin(node, node.place()) == Origin.MINE) {
          Node parent = tree.parent(node, Origin.MINE);
          (isAlive(parent) ? in(parent) : lost).add(node);
          alive++;
        }
      }
      Side theirs = tree.side(Origin.THEIRS);
      for (int entry = 0; entry < theirs.count(); entry++) {
        Node node = tree.node(Origin.THEIRS, entry);
        if (isAlive(node) && origin(node, node.place()) == Origin.THEIRS) {
          Node parent = tree.parent(node, Origin.THEIRS);
          if (isAlive(parent)) {
            insert(node, in(parent), theirs.children(theirs.parent(entry)));
          } else {
            lost.add(node);
          }
          alive++;
        }
      }
      in(tree.top()).addAll(lost);
    }

    private List<Node> in(Node parent) {
      return children.computeIfAbsent(parent, _ -> new ArrayList<>());
    }

    /**
     * Puts an entry where theirs has it. What mine put at the same place comes first.
     *
     * @param siblings the entries of theirs with the same parent
     */
    private void insert(Node node, List<Node> into, List<Integer> siblings) {
      int turn = Collections.binarySearch(siblings, node.at(Origin.THEIRS));
      int at = 0;
      if (turn > 0) {
        at = into.indexOf(tree.node(Origin.THEIRS, siblings.get(turn - 1))) + 1;
        if (at == 0) {
          into.add(node);
          return;
        }
      }
      while (at < into.size() && isPutByMine(into.get(at))) {
        at++;
      }
      into.add(at, node);
    }

    private boolean isPutByMine(Node node) {
      return node.isIn(Origin.MINE)
          && (node.isIn(Origin.ANCESTOR)
              ? !tree.isSettled(node, Origin.MINE)
              : !node.isIn(Origin.THEIRS));
    }

    // The text.

    void write() {
      Node top = tree.top();
      append(top, bodyOrigin(top), 0);
      writeChildren(top, new Parent(EntryPairs.TOP, 0, false));
      end();
    }

    /** Whether some entries are in each other, by a move of mine and a move of theirs. */
    boolean isIncomplete() {
      return reached != alive;
    }

    private Origin bodyOrigin(Node node) {
      return origin(node, node.body());
    }

    private void writeChildren(Node node, Parent parent) {
      int before = Integer.MAX_VALUE;
      for (Node child : children.getOrDefault(node, List.of())) {
        before = write(child, parent, before);
      }
    }

    /**
     * Writes an entry with those in it.
     *
     * @param before the level of the previous sibling
     * @return the level it has
     */
    private int write(Node node, Parent parent, int before) {
      reached++;
      Origin from = levelOrigin(node);
      Side side = tree.side(from);
      int own = side.level(node.at(from));
      int level = own;
      if (parent.shifted() || level <= parent.level() || level > before) {
        level += parent.level() - side.level(side.parent(node.at(from)));
        level = Math.min(Math.max(level, parent.level() + 1), before);
      }
      int at = written.size();
      add(node, bodyOrigin(node), level, parent);
      writeChildren(node, new Parent(at, level, level != own));
      if (choice(node).equals(Optional.of(Choice.BOTH))) {
        add(node, Origin.THEIRS, level, parent);
      }
      return level;
    }

    /** The stars go with the place; if it is the same on both sides, one may have changed them. */
    private Origin levelOrigin(Node node) {
      Origin place = origin(node, node.place());
      if (tree.hasOtherParent(node, place) || !node.isIn(place.other())) {
        return place;
      }
      if (tree.hasOtherParent(node, place.other())) {
        return place;
      }
      int ancestor = tree.side(Origin.ANCESTOR).level(node.at(Origin.ANCESTOR));
      return tree.side(place).level(node.at(place)) == ancestor ? place.other() : place;
    }

    private void add(Node node, Origin origin, int level, Parent parent) {
      end();
      int start = text.length();
      append(node, origin, level);
      written.add(new Written(new Span(start, text.length()), parent.at()));
    }

    private void append(Node node, Origin origin, int level) {
      MergeText body = tree.text(node, origin);
      Origin blanks = node.body() == Taken.CONFLICT ? origin : origin(node, node.blanks());
      text.repeat('*', level).append(body.body());
      String after = tree.text(node, blanks).blanks();
      if (!after.isEmpty()) {
        end();
        text.append(after);
      }
    }

    /** Ends the last line, if it has no end, as its file does. The end belongs to its entry. */
    private void end() {
      if (!MergeText.isComplete(text)) {
        text.append(newLine());
        if (!written.isEmpty()) {
          Written last = written.removeLast();
          written.add(new Written(new Span(last.span().start(), text.length()), last.parent()));
        }
      }
    }

    private String newLine() {
      for (Origin origin : List.of(Origin.MINE, Origin.THEIRS, Origin.ANCESTOR)) {
        SourceText source = tree.side(origin).source();
        int last = source.text().lastIndexOf('\n');
        if (last >= 0) {
          return last > 0 && source.text().charAt(last - 1) == '\r' ? "\r\n" : "\n";
        }
      }
      return "\n";
    }
  }
}
