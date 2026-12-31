package orgami.app.journal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageRow.Heading;

/**
 * An entry or a file as a page to read (plan/UI.md §3, right pane of the Journal): where it is, its
 * title with what is said of it, then each heading below as a section that folds, with its
 * paragraphs, lists, boxes, links, tables and blocks.
 *
 * <p>It writes nothing and opens nothing. A box, a link, a date and the wish to edit are {@link
 * PageRequest}s to its owner, who gives it the new text. It keeps what is folded, the place and the
 * part that has the keyboard when it gets another state of the same page; what is folded is known
 * by the titles of the headings, without their dates and counts.
 *
 * <p>Left out, as they are no text to read:
 *
 * <ul>
 *   <li>drawers with all that is in them, those of the properties and of the log included;
 *   <li>the planning line, whose dates are said in words under the title;
 *   <li>the lines {@code #+KEY: value}, those of a caption, a name, the formulas of a table
 *       included, and the first and last lines of a block; of a source block the language is said;
 *   <li>comments, {@code # text}, and the lines {@code CLOCK:};
 *   <li>blank lines, but those inside a block;
 *   <li>the marks of emphasis, the brackets and the target of a link that has a description, the
 *       brackets of a target;
 *   <li>of an item its bullet, which is drawn, and its counter {@code [@5]}; the margin that all
 *       lines of a block have, the colon of {@code : text}, the bars of a table, which are drawn.
 * </ul>
 *
 * <p>The lines of a paragraph are one text, which is broken where the page ends; two backslashes at
 * the end of a line break it there. A verse block keeps its lines. The text of a quotation has a
 * margin.
 *
 * <p>Whatever else Org does not read is a paragraph, and is shown as it is written. So are
 * entities, macros, footnote references, LaTeX, timestamps in a text and counts such as {@code
 * [1/3]}.
 *
 * <p>Keys: the page is one stop for the Tab key, which leaves it. Up and Down walk the parts: where
 * it is, the title, the sections, the boxes, the links, the dates of the text; if the next one is
 * far they scroll. Left and Right fold and unfold a section, Page Up, Page Down, Home and End
 * scroll. Space checks a box. Enter follows a link, goes to the day of a date, folds or unfolds a
 * section, and asks to edit elsewhere. So does a click in the text, where the owner wants it; the
 * triangle folds then.
 *
 * <p>Only the rows in sight have nodes.
 */
public final class PageView extends Control {
  /**
   * A part of the place of a page, such as the file that it is in.
   *
   * @param action goes there
   */
  public record Where(String text, Runnable action) {}

  static final PseudoClass DRAFT = PseudoClass.getPseudoClass("draft");

  private final Messages messages;
  private final ObjectProperty<PageContent> content = new SimpleObjectProperty<>(this, "content");
  private final ObjectProperty<List<Where>> where =
      new SimpleObjectProperty<>(this, "where", List.of());
  private final StringProperty when = new SimpleStringProperty(this, "when", "");
  private final StringProperty lineForTitle = new SimpleStringProperty(this, "lineForTitle", "");
  private final IntegerProperty textWidth = new SimpleIntegerProperty(this, "textWidth");
  private final BooleanProperty boxesDisabled = new SimpleBooleanProperty(this, "boxesDisabled");
  private final BooleanProperty editOffered = new SimpleBooleanProperty(this, "editOffered", true);
  private final BooleanProperty editedOnClick = new SimpleBooleanProperty(this, "editedOnClick");
  private final BooleanProperty marksTasks = new SimpleBooleanProperty(this, "marksTasks");
  private final BooleanProperty draft = new SimpleBooleanProperty(this, "draft");
  private final Set<String> folded = new HashSet<>();

  /** What was folded of the pages that were opened as their files ask for, by their keys. */
  private final Map<String, Set<String>> foldedAtStart = new HashMap<>();

  private Consumer<PageRequest> handler = _ -> {};

  /** Makes a page that shows nothing yet. */
  public PageView(Messages messages) {
    this.messages = messages;
    getStyleClass().add("page-view");
    setFocusTraversable(true);
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("page.help"));
    draft.subscribe(now -> pseudoClassStateChanged(DRAFT, now));
    content.subscribe(now ->
        setAccessibleText(
            messages.text("page.name", now == null ? "" : PageRuns.plain(now.title().runs()))));
  }

  /** What is shown; null for nothing. */
  public ObjectProperty<PageContent> contentProperty() {
    return content;
  }

  public void setContent(PageContent value) {
    content.set(value);
  }

  /** Where the page is, the outermost first: the line over its title. */
  public ObjectProperty<List<Where>> whereProperty() {
    return where;
  }

  /** A time of the page that is said with its dates, under the title; empty for none. */
  public StringProperty whenProperty() {
    return when;
  }

  /** A line that is drawn in the place of the title, in the size of the text; empty for none. */
  StringProperty lineForTitleProperty() {
    return lineForTitle;
  }

  /**
   * How wide the text is at most, in ems of its own size; 0 for the whole width. A narrower text is
   * in the middle.
   */
  public IntegerProperty textWidthProperty() {
    return textWidth;
  }

  /** What is free on each side of the text in a page of some width, besides its own margins. */
  double sideOf(double width) {
    return getSkin() instanceof PageSkin skin ? skin.sideOf(width) : 0;
  }

  /** The height of the title and of some lines of text under it; 0 without a page. */
  double heightWithLines(int lines, double width) {
    return getSkin() instanceof PageSkin skin ? skin.heightWithLines(lines, width) : 0;
  }

  /** Whether the boxes are shown and cannot be checked, as in a preview or a read-only file. */
  public BooleanProperty boxesDisabledProperty() {
    return boxesDisabled;
  }

  /** Whether the text can be edited: without it there is no pencil and no {@code Edit}. */
  public BooleanProperty editOfferedProperty() {
    return editOffered;
  }

  /** Whether a click in the text asks to edit it there; otherwise a double click does. */
  public BooleanProperty editedOnClickProperty() {
    return editedOnClick;
  }

  /** Whether a heading that has a state has the mark of a task, which marks it done. */
  BooleanProperty marksTasksProperty() {
    return marksTasks;
  }

  /**
   * Whether the page is of a text that is not in the files yet: pale, with a caret after its last
   * line. A click anywhere asks to write it.
   */
  public BooleanProperty draftProperty() {
    return draft;
  }

  /** Sets what does what the user asks for. */
  public void setOnRequest(Consumer<PageRequest> value) {
    handler = value;
  }

  void request(PageRequest request) {
    handler.accept(request);
  }

  public boolean isFolded(Heading heading) {
    return folded.contains(heading.key());
  }

  /**
   * Folds the sections of a page that is about to be shown as its file asks for, the first time
   * only: then they stay as the user leaves them. If the preferences do not say so any more, what
   * was folded by this opens.
   */
  void foldAtStart(PageContent page) {
    if (page.foldedAtStart().isPresent()) {
      if (!foldedAtStart.containsKey(page.key())) {
        Set<String> sections = page.foldedAtStart().get();
        foldedAtStart.put(page.key(), sections);
        folded.addAll(sections);
      }
    } else {
      Set<String> sections = foldedAtStart.remove(page.key());
      if (sections != null) {
        folded.removeAll(sections);
      }
    }
  }

  /** Whether something is folded, or was as its file asks for. */
  boolean hasFolds() {
    return !folded.isEmpty() || !foldedAtStart.isEmpty();
  }

  /** The title and the rows that no fold hides; none without a page. */
  List<PageRow> visibleRows() {
    if (content.get() == null) {
      return List.of();
    }
    List<PageRow> all = new ArrayList<>();
    all.add(content.get().title());
    int hidden = Integer.MAX_VALUE;
    for (PageRow one : content.get().rows()) {
      boolean heading = one instanceof Heading;
      if (heading ? one.depth() > hidden : one.depth() >= hidden) {
        continue;
      }
      hidden = Integer.MAX_VALUE;
      all.add(one);
      if (one instanceof Heading title && isFolded(title)) {
        hidden = title.depth();
      }
    }
    return all;
  }

  /** Folds or unfolds a section, and tells the owner if that changes something. */
  public void setFolded(Heading heading, boolean value) {
    if (heading.empty()) {
      return;
    }
    if (value ? folded.add(heading.key()) : folded.remove(heading.key())) {
      if (getSkin() instanceof PageSkin skin) {
        skin.foldsChanged();
      }
      request(new PageRequest.Fold(heading, value));
    }
  }

  /**
   * Brings the part of the page at an offset of the text of the file to the top, unfolding the
   * sections that it is in. To be called once the page is in a window.
   */
  public void reveal(int offset) {
    if (content.get() == null) {
      return;
    }
    Heading[] open = new Heading[content.get().rows().size() + 1];
    PageRow found = content.get().title();
    for (PageRow row : content.get().rows()) {
      if (row.start() > offset) {
        break;
      }
      if (row instanceof Heading heading) {
        open[heading.depth()] = heading;
      }
      found = row;
    }
    int depth = found instanceof Heading ? found.depth() - 1 : found.depth();
    for (int i = 1; i <= depth; i++) {
      setFolded(open[i], false);
    }
    if (getSkin() instanceof PageSkin skin) {
      skin.showAtTop(found);
    }
  }

  /** Scrolls to the end of the page, if it is higher than its place. */
  void showEnd() {
    if (getSkin() instanceof PageSkin skin) {
      skin.showEnd();
    }
  }

  /** The titles whose sections are folded, by their places in the text of the file. */
  public Set<Integer> foldedInFile() {
    return content.get() == null
        ? Set.of()
        : headings().filter(this::isFolded).map(Heading::start).collect(Collectors.toSet());
  }

  /** Folds these sections and unfolds the others, without telling the owner. */
  void setFoldedInFile(Set<Integer> starts) {
    if (content.get() == null) {
      return;
    }
    headings()
        .filter(heading -> !heading.empty())
        .forEach(heading -> {
          if (starts.contains(heading.start())) {
            folded.add(heading.key());
          } else {
            folded.remove(heading.key());
          }
        });
    if (getSkin() instanceof PageSkin skin) {
      skin.foldsChanged();
    }
  }

  private Stream<Heading> headings() {
    return content.get().rows().stream().filter(Heading.class::isInstance).map(Heading.class::cast);
  }

  /**
   * Where the line of the screen is that has a place of the text; nothing if it is not in sight.
   */
  public OptionalDouble lineAt(int offset) {
    return getSkin() instanceof PageSkin skin ? skin.lineAt(offset) : OptionalDouble.empty();
  }

  /** Brings the line that has a place of the text to a height, as far as the page is scrolled. */
  void showLineAt(int offset, double y) {
    if (getSkin() instanceof PageSkin skin) {
      skin.showLineAt(offset, y);
    }
  }

  /** Where in the text of the file the top of what is in sight is; nothing at the start. */
  public OptionalInt topOffset() {
    return getSkin() instanceof PageSkin skin
        ? skin.top().map(row -> OptionalInt.of(row.start())).orElseGet(OptionalInt::empty)
        : OptionalInt.empty();
  }

  Messages messages() {
    return messages;
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new PageSkin(this);
  }
}
