package orgami.app.journal;

import java.util.List;
import java.util.Optional;
import orgami.app.model.DateMark;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.PriorityLabel;
import orgami.app.model.ListItem.TagMark;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.ItemPlace;
import orgami.orgcore.tree.CheckboxState;

/** A part of a page from its left to its right side: a title, a paragraph, an item. Immutable. */
public sealed interface PageRow {
  /** The mark of an item that has no number. */
  String BULLET = "•";

  /** How many sections of the page it is in; for the title of a section, that one included. */
  int depth();

  /** The entry that its text belongs to; nothing before the first headline of a file. */
  Optional<EntryInfo> entry();

  /** Where it starts in the text of the file. */
  int start();

  List<PageRun> runs();

  /**
   * What is said of an entry besides its title and its text.
   *
   * @param dates those of its planning line
   */
  record Facts(
      Optional<KeywordMark> keyword,
      Optional<PriorityLabel> priority,
      List<TagMark> tags,
      List<DateMark> dates) {
    static final Facts NONE = new Facts(Optional.empty(), Optional.empty(), List.of(), List.of());

    public Facts {
      tags = List.copyOf(tags);
      dates = List.copyOf(dates);
    }

    public boolean isEmpty() {
      return keyword.isEmpty() && priority.isEmpty() && tags.isEmpty() && dates.isEmpty();
    }
  }

  /** The title of the page. */
  record Title(Optional<EntryInfo> entry, int start, List<PageRun> runs, Facts facts)
      implements PageRow {
    public Title {
      runs = List.copyOf(runs);
    }

    @Override
    public int depth() {
      return 0;
    }

    @Override
    public String toString() {
      return "Title[start=" + start + "]";
    }
  }

  /**
   * The title of a section.
   *
   * @param key the same for this heading in another state of the text, if the titles are the same
   * @param empty whether there is nothing to fold
   */
  record Heading(
      int depth,
      Optional<EntryInfo> entry,
      int start,
      List<PageRun> runs,
      Facts facts,
      String key,
      boolean empty)
      implements PageRow {
    public Heading {
      runs = List.copyOf(runs);
    }

    @Override
    public String toString() {
      return "Heading[depth=" + depth + ", start=" + start + "]";
    }
  }

  /**
   * A paragraph, alone or in the item of a list.
   *
   * @param indent how many lists it is in
   * @param mark the number, or {@link #BULLET}, for the first text of an item
   */
  record Body(
      int depth,
      Optional<EntryInfo> entry,
      int start,
      List<PageRun> runs,
      int indent,
      Optional<String> mark,
      Optional<Box> box)
      implements PageRow {
    public Body {
      runs = List.copyOf(runs);
    }

    @Override
    public String toString() {
      return "Body[depth=" + depth + ", start=" + start + ", indent=" + indent + "]";
    }
  }

  /** The box of an item. */
  record Box(CheckboxState state, BoxPlace place) {}

  /**
   * Which box it is.
   *
   * @param offset where the line of the item starts in the text of the file
   * @param entry the entry of the item; nothing before the first headline
   * @param item the same place as {@code ToggleCheckbox} wants it
   */
  record BoxPlace(int offset, Optional<EntryInfo> entry, ItemPlace item) {}

  /**
   * Lines in a fixed-width face: a table or a block, or a part of a long one.
   *
   * @param caption the language of a source block, over its first part
   * @param first whether it is the first part
   * @param last whether it is the last part
   */
  record Fixed(
      int depth,
      Optional<EntryInfo> entry,
      int start,
      List<PageRun> runs,
      int indent,
      Kind kind,
      Optional<String> caption,
      boolean first,
      boolean last)
      implements PageRow {
    /** What the lines are. */
    public enum Kind {
      TABLE,
      BLOCK
    }

    public Fixed {
      runs = List.copyOf(runs);
    }

    @Override
    public String toString() {
      return "Fixed[" + kind + ", depth=" + depth + ", start=" + start + "]";
    }
  }

  /** A line across the page: five hyphens or more. */
  record Rule(int depth, Optional<EntryInfo> entry, int start, int indent) implements PageRow {
    @Override
    public List<PageRun> runs() {
      return List.of();
    }
  }
}
