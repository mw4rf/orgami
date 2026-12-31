package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;
import javafx.scene.text.HitInfo;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.controls.DateLabel;
import orgami.app.controls.KeywordBadge;
import orgami.app.controls.PageMeasures;
import orgami.app.controls.TagPill;
import orgami.app.controls.TaskMark;
import orgami.app.controls.WordFlow;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.Facts;
import orgami.app.journal.PageRow.Fixed;
import orgami.app.journal.PageRow.Heading;
import orgami.app.journal.PageRow.Rule;
import orgami.app.journal.PageRow.Title;
import orgami.app.journal.PageView.Where;
import orgami.app.model.DateMark;
import orgami.app.model.DateWords;
import orgami.app.model.TitleRun.Style;
import orgami.app.theme.Icon;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.CheckboxState;

/** The node of one row of a page. It is made for its row and does not change. */
final class PageRowNode extends Region {
  private static final PseudoClass FOLDED = PseudoClass.getPseudoClass("folded");
  private static final PseudoClass CHECKED = PseudoClass.getPseudoClass("checked");
  private static final PseudoClass FIRST = PseudoClass.getPseudoClass("first");
  private static final PseudoClass LAST = PseudoClass.getPseudoClass("last");
  private static final PseudoClass HIGHEST = PseudoClass.getPseudoClass("highest");
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass LATE = PseudoClass.getPseudoClass("late");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  /** In units of the size of the text. */
  private static final double GAP = 0.45;

  private final PageView view;
  private final Messages messages;
  private final PageRow row;

  /** The size of the text of the page, whatever that of the row is. */
  private final Text unit = new Text(" ");

  private final List<PagePart> parts = new ArrayList<>();
  private final TextFlow flow = new TextFlow();

  /** The runs that the pieces of text of the flow show, in the same order. */
  private final List<PageRun> shown = new ArrayList<>();

  /** What each piece of text of the flow leads to. */
  private final List<Optional<InlineObject>> targets = new ArrayList<>();

  private Region leading;

  /** The state of a heading. */
  private StackPane task;

  private Label mark;
  private Region bullet;
  private Label caption;
  private TextFlow where;
  private Region facts;
  private StackPane pencil;

  PageRowNode(PageView view, PageRow row) {
    this.view = view;
    this.messages = view.messages();
    this.row = row;
    unit.getStyleClass().add("page-unit");
    unit.setManaged(false);
    unit.setMouseTransparent(true);
    // Inside the row: the row takes the pointer wherever something of it is.
    unit.setTextOrigin(VPos.TOP);
    getChildren().add(unit);
    getStyleClass().add("page-row");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    switch (row) {
      case Title title -> title(title);
      case Heading heading -> heading(heading);
      case Body body -> body(body);
      case Fixed fixed -> fixed(fixed);
      case Rule _ -> {
        getStyleClass().add("page-rule");
        leading = new Region();
        leading.getStyleClass().add("page-rule-line");
        getChildren().add(leading);
        setAccessibleText(messages.text("page.rule"));
      }
    }
  }

  PageRow row() {
    return row;
  }

  List<PagePart> parts() {
    return parts;
  }

  // --- Content -----------------------------------------------------------------

  private void title(Title title) {
    getStyleClass().add("page-top");
    List<Where> places = view.whereProperty().get();
    if (!places.isEmpty()) {
      where = new TextFlow();
      where.getStyleClass().add("page-where");
      for (Where place : places) {
        if (!where.getChildren().isEmpty()) {
          Text between = new Text("  /  ");
          between.getStyleClass().add("page-where-text");
          where.getChildren().add(between);
        }
        PagePart.Words words =
            new PagePart.Words(
                place.text(), messages.text("page.where", place.text()), place.action());
        words.getStyleClass().addAll("page-where-text", "page-where-place");
        where.getChildren().add(words);
        parts.add(new PagePart(PagePart.Kind.WHERE, words, place.action()));
      }
      getChildren().add(where);
    }
    flow.getStyleClass().add("page-name");
    // The ring goes round the words, not round the pencil.
    flow.setAccessibleRole(AccessibleRole.TEXT);
    String line = view.lineForTitleProperty().get();
    if (!line.isEmpty()) {
      flow.getStyleClass().add("page-name-line");
    }
    List<PageRun> runs =
        line.isEmpty()
            ? title.runs()
            : List.of(new PageRun(line, Set.of(), title.start(), Optional.empty()));
    String spoken = messages.text("page.title", PageRuns.plain(runs));
    flow.setAccessibleText(spoken);
    parts.add(new PagePart(PagePart.Kind.TITLE, flow, () -> {}));
    text(runs);
    if (view.editOfferedProperty().get()) {
      pencil = new StackPane(Icon.PENCIL.node());
      pencil.getStyleClass().add("page-pencil");
      pencil.setPickOnBounds(true);
      pencil.setAccessibleRole(AccessibleRole.BUTTON);
      pencil.setAccessibleText(messages.text("page.edit"));
      pencil.setOnMouseClicked(event -> {
        view.request(new PageRequest.Write());
        event.consume();
      });
      getChildren().add(pencil);
    }
    String when = view.whenProperty().get();
    facts(view.contentProperty().get().shown(title.facts()), true, when);
    setAccessibleText(joined(joined(spoken, when), spoken(title.facts())));
  }

  private void heading(Heading heading) {
    getStyleClass().addAll("page-heading", "page-heading-" + Math.min(3, heading.depth()));
    if (!heading.empty()) {
      leading = new Region();
      leading.getStyleClass().add("page-triangle");
      getChildren().add(leading);
    }
    boolean folded = view.isFolded(heading);
    pseudoClassStateChanged(FOLDED, folded);
    Runnable fold = () -> view.setFolded(heading, !view.isFolded(heading));
    parts.add(new PagePart(PagePart.Kind.HEADING, this, flow, fold));
    if (hasTask(view, heading)) {
      EntryInfo entry = heading.entry().orElseThrow();
      boolean done = entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
      Runnable toggle =
          () -> {
            if (!view.boxesDisabledProperty().get()) {
              view.request(new PageRequest.Mark(entry));
            }
          };
      task =
          new PagePart.TaskBox(
              TaskMark.isRound(entry.entry().planning()),
              done,
              messages.text(
                  done ? "page.task.unmark" : "page.task.mark", PageRuns.plain(heading.runs())),
              toggle);
      task.setDisable(view.boxesDisabledProperty().get());
      parts.add(new PagePart(PagePart.Kind.BOX, task, toggle));
      getChildren().add(task);
    }
    text(heading.runs());
    facts(view.contentProperty().get().shown(heading.facts()), false, "");
    String name =
        messages.text(
            heading.empty()
                ? "page.heading"
                : folded ? "page.heading.folded" : "page.heading.unfolded",
            PageRuns.plain(heading.runs()),
            heading.depth());
    setAccessibleText(joined(name, spoken(heading.facts())));
  }

  /** Whether a heading has a state that the page marks. */
  static boolean hasTask(PageView view, Heading heading) {
    return view.marksTasksProperty().get()
        && heading.entry().flatMap(EntryInfo::keyword).isPresent();
  }

  private void body(Body body) {
    getStyleClass().add("page-body");
    if (body.indent() > 0) {
      getStyleClass().add("page-item");
    }
    String text = PageRuns.plain(body.runs());
    String spoken = text;
    String sign = body.mark().orElse("");
    if (sign.equals(PageRow.BULLET)) {
      // The box is the mark of an item that has one, unless it is numbered.
      if (body.box().isEmpty()) {
        bullet = new Region();
        bullet.getStyleClass().add("page-bullet");
        getChildren().add(bullet);
      }
    } else if (!sign.isEmpty()) {
      mark = new Label(sign);
      mark.getStyleClass().add("page-mark");
      mark.setMinWidth(USE_PREF_SIZE);
      getChildren().add(mark);
      spoken = sign + " " + text;
    }
    if (body.box().isPresent()) {
      CheckboxState state = body.box().get().state();
      pseudoClassStateChanged(CHECKED, state == CheckboxState.CHECKED);
      spoken =
          messages.text(
              switch (state) {
                case EMPTY -> "page.box.empty";
                case CHECKED -> "page.box.checked";
                case PARTIAL -> "page.box.partial";
              },
              text);
      Runnable toggle =
          () -> {
            if (!view.boxesDisabledProperty().get()) {
              view.request(new PageRequest.Toggle(body.box().get().place()));
            }
          };
      leading = new PagePart.BoxMark(state, spoken, toggle);
      leading.setDisable(view.boxesDisabledProperty().get());
      parts.add(new PagePart(PagePart.Kind.BOX, leading, toggle));
      getChildren().add(leading);
    }
    text(body.runs());
    setAccessibleText(spoken.isBlank() ? messages.text("page.empty-item") : spoken);
  }

  private void fixed(Fixed fixed) {
    getStyleClass().add("page-fixed");
    leading = new Region();
    leading.getStyleClass().add("page-fixed-ground");
    leading.pseudoClassStateChanged(FIRST, fixed.first());
    leading.pseudoClassStateChanged(LAST, fixed.last());
    pseudoClassStateChanged(FIRST, fixed.first());
    pseudoClassStateChanged(LAST, fixed.last());
    getChildren().add(leading);
    fixed
        .caption()
        .ifPresent(language -> {
          caption = new Label(language);
          caption.getStyleClass().add("page-caption");
          getChildren().add(caption);
        });
    text(fixed.runs());
    setAccessibleText(
        messages.text(
            fixed.kind() == Fixed.Kind.TABLE ? "page.table" : "page.block",
            PageRuns.plain(fixed.runs())));
  }

  private void text(List<PageRun> runs) {
    getChildren().add(flow);
    flow.getStyleClass().add("page-flow");
    SourceText source = view.contentProperty().get().source();
    InlineObject last = null;
    for (PageRun run : runs) {
      if (run.text().isEmpty()) {
        continue;
      }
      if (!shown.isEmpty() && PageRuns.goesOn(source, shown.getLast(), run)) {
        Text before = (Text) flow.getChildren().getLast();
        before.setText(before.getText() + run.text());
        shown.add(run);
        continue;
      }
      Text piece;
      InlineObject target = run.target().orElse(null);
      if (target == null) {
        piece = new Text(run.text());
      } else {
        String words =
            runs.stream()
                .filter(one -> one.target().filter(target::equals).isPresent())
                .map(PageRuns::words)
                .collect(Collectors.joining())
                .replace('\n', ' ');
        PageRequest request;
        String spoken;
        if (target instanceof Link link) {
          request = new PageRequest.Follow(row.entry(), source, link);
          spoken = messages.text("page.link", words, source.text(link.target()));
        } else {
          LocalDate day = run.day().orElseThrow();
          request = new PageRequest.GoToDay(day);
          spoken = messages.text("page.date", words, new DateWords(messages, day).full(day));
        }
        Runnable follow = () -> view.request(request);
        piece = new PagePart.Words(run.text(), spoken, follow);
        // The pieces of a link are one part, whose ring goes round the first.
        if (target != last) {
          parts.add(new PagePart(PagePart.Kind.LINK, piece, follow));
        }
      }
      last = target;
      piece.getStyleClass().add("page-run");
      for (Style style : run.styles()) {
        piece
            .getStyleClass()
            .add("page-run-" + style.name().toLowerCase(Locale.ROOT).replace('_', '-'));
      }
      if (run.date().isPresent()) {
        piece.getStyleClass().add("page-run-date");
      }
      flow.getChildren().add(piece);
      targets.add(run.target());
      shown.add(run);
    }
  }

  /**
   * @param when a time that is said before the dates; may be empty
   */
  private void facts(Facts some, boolean whole, String when) {
    if (some.isEmpty() && when.isEmpty()) {
      return;
    }
    List<Node> words = new ArrayList<>();
    some.keyword()
        .ifPresent(keyword -> {
          KeywordBadge badge = new KeywordBadge();
          badge.show(keyword);
          words.add(badge);
        });
    some.priority()
        .ifPresent(priority -> {
          Label label = new Label(priority.text());
          label.getStyleClass().add("priority-mark");
          label.pseudoClassStateChanged(HIGHEST, priority.highest());
          words.add(label);
        });
    if (!when.isEmpty()) {
      Label label = new Label(when);
      label.getStyleClass().addAll("page-date", "page-when");
      words.add(label);
    }
    for (DateMark date : some.dates()) {
      if (whole) {
        Label label = new Label(date.description());
        label.getStyleClass().add("page-date");
        label.pseudoClassStateChanged(SOON, date.tone() == DateMark.Tone.SOON);
        label.pseudoClassStateChanged(LATE, date.tone() == DateMark.Tone.LATE);
        label.pseudoClassStateChanged(OVERDUE, date.tone() == DateMark.Tone.OVERDUE);
        words.add(label);
      } else {
        DateLabel label = new DateLabel(date.kind());
        label.show(date);
        words.add(label);
      }
    }
    some.tags()
        .forEach(tag -> {
          TagPill pill = new TagPill();
          pill.show(tag);
          words.add(pill);
        });
    facts = new WordFlow(words.toArray(Node[]::new));
    facts.getStyleClass().add("page-facts");
    facts.setMouseTransparent(true);
    getChildren().add(facts);
  }

  private String spoken(Facts all) {
    Facts some = view.contentProperty().get().shown(all);
    return Stream.of(
            some.keyword().map(keyword -> keyword.word()).stream(),
            some
                .priority()
                .map(priority -> messages.text("capture.read.priority", priority.text()))
                .stream(),
            some.dates().stream().map(DateMark::description),
            some.tags().stream().map(tag -> tag.name()))
        .flatMap(words -> words)
        .collect(Collectors.joining(", "));
  }

  private static String joined(String one, String other) {
    return other.isEmpty() ? one : one + ", " + other;
  }

  // --- The pointer ---------------------------------------------------------------

  /** The part that a node of this row belongs to, with its place among them. */
  OptionalInt partOf(Node picked) {
    Optional<InlineObject> target =
        picked instanceof Text && flow.getChildren().contains(picked)
            ? targets.get(flow.getChildren().indexOf(picked))
            : Optional.empty();
    if (target.isPresent()) {
      int first = 0;
      while (!targets.get(first).equals(target)) {
        first++;
      }
      picked = flow.getChildren().get(first);
    }
    for (Node node = picked; node != null; node = node.getParent()) {
      for (int i = 0; i < parts.size(); i++) {
        if (parts.get(i).node() == node) {
          return OptionalInt.of(i);
        }
      }
      if (node == this) {
        break;
      }
    }
    return OptionalInt.empty();
  }

  /** Returns the offset in the file of the character that is the nearest to a point of the row. */
  int offsetAt(double x, double y) {
    if (shown.isEmpty()
        || row instanceof Title title
            && (title.entry().isEmpty() || !view.lineForTitleProperty().get().isEmpty())) {
      return row.start();
    }
    Point2D point = flow.parentToLocal(x, y);
    HitInfo hit =
        flow.getHitInfo(
            new Point2D(
                Math.clamp(point.getX(), 0, Math.max(0, flow.getWidth())),
                Math.clamp(point.getY(), 0, Math.max(0, flow.getHeight() - 1))));
    int at = hit.getCharIndex();
    for (PageRun run : shown) {
      if (at < run.text().length()) {
        return run.start() + at + (hit.isLeading() || run.text().charAt(at) == '\n' ? 0 : 1);
      }
      at -= run.text().length();
    }
    PageRun last = shown.getLast();
    return last.start() + last.text().length();
  }

  /** Whether a point is before the text of the row, where the signs are. */
  boolean isBeforeText(double x) {
    return x < flow.getLayoutX();
  }

  /** Where in the row the line of the screen is that has a place of the text of the file. */
  double lineAt(int offset) {
    int at = 0;
    for (PageRun run : shown) {
      if (offset < run.start() + run.text().length()) {
        at += Math.max(0, offset - run.start());
        break;
      }
      at += run.text().length();
    }
    layout();
    for (PathElement element : flow.getCaretShape(at, true)) {
      if (element instanceof MoveTo top) {
        return flow.getLayoutY() + top.getY();
      }
    }
    return flow.getLayoutY();
  }

  void edit(int offset) {
    if (view.editOfferedProperty().get()) {
      view.request(new PageRequest.Edit(offset));
    }
  }

  // --- Places --------------------------------------------------------------------

  private double em() {
    return unit.getFont().getSize();
  }

  /** Where the text of the sections of a depth starts. */
  private double margin(int depth) {
    return PageMeasures.margin(em(), depth);
  }

  /** Where the text of the row starts, from its left inset. */
  private double textX() {
    return switch (row) {
      case Title _ -> 0;
      case Heading heading ->
          margin(heading.depth()) + (task == null ? 0 : PageMeasures.sign(em()));
      case Rule rule -> margin(rule.depth()) + listX(rule.indent() + 1);
      case Fixed fixed -> margin(fixed.depth()) + listX(fixed.indent() + 1);
      case Body body ->
          margin(body.depth())
              + (body.mark().isPresent()
                  ? listX(body.indent()) + markWidth() + boxWidth()
                  : listX(body.indent() + 1));
    };
  }

  private double listX(int indent) {
    return PageMeasures.list(em(), indent);
  }

  private double markWidth() {
    if (bullet != null) {
      return PageMeasures.sign(em());
    }
    return mark == null ? 0 : PageMeasures.number(em(), mark.prefWidth(-1));
  }

  private double boxWidth() {
    return row instanceof Body && leading != null ? PageMeasures.sign(em()) : 0;
  }

  private double pencilWidth() {
    return pencil == null ? 0 : pencil.prefWidth(-1) + em() * GAP;
  }

  private double inner(double width) {
    return Math.max(1, width - snappedLeftInset() - snappedRightInset());
  }

  private double factsGap() {
    return Math.round(em() * (row instanceof Title ? GAP : GAP / 2));
  }

  private double blockPadding() {
    return row instanceof Fixed ? PageMeasures.block(em()) : 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 0;
  }

  @Override
  protected double computePrefHeight(double width) {
    double room = inner(width) - textX() - pencilWidth() - 2 * blockPadding();
    double height =
        row instanceof Rule
            ? em()
            : Math.max(
                flow.prefHeight(Math.max(1, room)), pencil == null ? 0 : pencil.prefHeight(-1));
    if (row instanceof Fixed fixed) {
      height += (fixed.first() ? blockPadding() * 0.7 : 0) + (fixed.last() ? blockPadding() : 0);
    }
    if (caption != null) {
      height += caption.prefHeight(-1);
    }
    if (where != null) {
      height += where.prefHeight(inner(width)) + em() * GAP;
    }
    if (facts != null) {
      height += facts.prefHeight(Math.max(1, inner(width) - textX())) + factsGap();
    }
    return snappedTopInset() + Math.ceil(height) + snappedBottomInset();
  }

  @Override
  protected void layoutChildren() {
    double left = snappedLeftInset();
    double width = inner(getWidth());
    double y = snappedTopInset();
    double x = left + textX();
    if (row instanceof Rule) {
      leading.resizeRelocate(x, Math.round(y + em() / 2), left + width - x, 1);
      return;
    }
    if (where != null) {
      double height = where.prefHeight(width);
      where.resizeRelocate(left, y, width, height);
      y += height + em() * GAP;
    }
    if (row instanceof Fixed fixed) {
      double bottom = getHeight() - snappedBottomInset();
      leading.resizeRelocate(x, y, left + width - x, bottom - y);
      y += fixed.first() ? blockPadding() * 0.7 : 0;
      x += blockPadding();
      if (caption != null) {
        double height = caption.prefHeight(-1);
        caption.resizeRelocate(x, y, Math.min(caption.prefWidth(-1), width), height);
        y += height;
      }
    }
    double room = Math.max(1, left + width - x - pencilWidth() - blockPadding());
    double height = flow.prefHeight(room);
    // The ring of a title is round its words.
    double wide =
        row instanceof Title || row instanceof Heading
            ? Math.min(room, Math.ceil(flow.prefWidth(-1)) + 1)
            : room;
    flow.resizeRelocate(x, y, wide, height);
    double line = lineHeight();
    if (pencil != null) {
      double size = pencil.prefWidth(-1);
      pencil.resizeRelocate(
          left + width - size, Math.round(y + (line - size) / 2), size, pencil.prefHeight(-1));
    }
    if (row instanceof Heading && leading != null) {
      double size = PageMeasures.triangle(em());
      leading.resizeRelocate(
          x - (task == null ? 0 : PageMeasures.sign(em())) - PageMeasures.gutter(em()),
          Math.round(y + (line - size) / 2),
          size,
          size);
    }
    if (task != null) {
      double size = PageMeasures.box(em());
      task.resizeRelocate(
          x - PageMeasures.sign(em()), Math.round(y + (line - size) / 2), size, size);
    }
    if (row instanceof Body body) {
      double at = left + margin(body.depth()) + listX(body.indent());
      if (bullet != null) {
        double size = PageMeasures.bullet(em());
        bullet.resizeRelocate(
            at + PageMeasures.beforeBullet(em()), Math.round(y + (line - size) / 2), size, size);
        at += markWidth();
      }
      if (mark != null) {
        double high = mark.prefHeight(-1);
        mark.resizeRelocate(at, Math.round(y + (line - high) / 2), mark.prefWidth(-1), high);
        at += markWidth();
      }
      if (leading != null) {
        double size = PageMeasures.box(em());
        leading.resizeRelocate(at, Math.round(y + (line - size) / 2), size, size);
      }
    }
    if (facts != null) {
      double most = Math.max(1, left + width - x);
      facts.resizeRelocate(x, y + height + factsGap(), most, facts.prefHeight(most));
    }
  }

  private double lineHeight() {
    return flow.getChildren().isEmpty()
        ? unit.getLayoutBounds().getHeight()
        : flow.getChildren().getFirst() instanceof Text first
            ? PageMeasures.line(first.getFont().getSize())
            : em();
  }

  // --- Screen readers --------------------------------------------------------------

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    if (attribute == AccessibleAttribute.EXPANDED && row instanceof Heading heading) {
      return !view.isFolded(heading);
    }
    return super.queryAccessibleAttribute(attribute, parameters);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    if (row instanceof Heading heading) {
      switch (action) {
        case EXPAND -> view.setFolded(heading, false);
        case COLLAPSE -> view.setFolded(heading, true);
        case FIRE -> view.setFolded(heading, !view.isFolded(heading));
        default -> super.executeAccessibleAction(action, parameters);
      }
    } else {
      super.executeAccessibleAction(action, parameters);
    }
  }
}
