package orgami.app.journal;

import java.time.LocalDate;
import java.util.Optional;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;

/** What the user asks of a page. The page itself writes and opens nothing. */
public sealed interface PageRequest {
  /** To check a box, or to empty it. The page shows it once it gets the new text. */
  record Toggle(BoxPlace box) implements PageRequest {}

  /**
   * To go where a link leads.
   *
   * @param entry the entry that the link is in; nothing before the first headline
   * @param source the text of the file, in which the spans of the link are
   */
  record Follow(Optional<EntryInfo> entry, SourceText source, Link link) implements PageRequest {
    @Override
    public String toString() {
      return "Follow[" + link.kind() + "]";
    }
  }

  /** To go to the page of a day that the text names by a timestamp. */
  record GoToDay(LocalDate day) implements PageRequest {}

  /** To mark the task of a heading done, or to open it again. */
  record Mark(EntryInfo entry) implements PageRequest {
    @Override
    public String toString() {
      return "Mark[]";
    }
  }

  /**
   * To edit the text.
   *
   * @param offset the place in the text of the file that is the nearest to what was pointed at
   */
  record Edit(int offset) implements PageRequest {}

  /** To write the text from its end, or to read it again if it is written: what the pencil asks. */
  record Write() implements PageRequest {}

  /** Tells that a section was folded or unfolded, which is done. */
  record Fold(PageRow.Heading heading, boolean folded) implements PageRequest {}
}
