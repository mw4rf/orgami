package orgami.app.views;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.Mentioned;
import orgami.engine.index.EntryInfo;

/**
 * The part of the inspector that lists what links to an entry or to a file, and below what mentions
 * it without a link; not there if nothing does. Used on the JavaFX Application Thread.
 */
public final class BacklinkSection extends VBox {
  private final Messages messages;
  private final BiConsumer<Path, Optional<EntryInfo>> open;
  private final BiConsumer<Mentioned.Target, Mentioned.Row> link;
  private final Label name = new Label();
  private final Label title = new Label();
  private final VBox rows = new VBox();
  private final VBox linked = new VBox(title, rows);
  private final Label mentionsTitle = new Label();
  private final VBox mentionRows = new VBox();
  private final VBox mentioned = new VBox(mentionsTitle, mentionRows);
  private final Label nothing = new Label();
  private LinkedFrom shown = LinkedFrom.NONE;
  private Mentioned mentions = Mentioned.NONE;

  /**
   * @param open goes to an entry or a file of the lists
   * @param link makes a mention a link
   */
  public BacklinkSection(
      Messages messages,
      BiConsumer<Path, Optional<EntryInfo>> open,
      BiConsumer<Mentioned.Target, Mentioned.Row> link) {
    this.messages = messages;
    this.open = open;
    this.link = link;
    getStyleClass().add("backlinks");
    name.getStyleClass().add("inspector-heading");
    name.setWrapText(true);
    title.getStyleClass().add("inspector-section");
    rows.getStyleClass().add("backlink-rows");
    linked.getStyleClass().add("backlink-list");
    mentionsTitle.getStyleClass().add("inspector-section");
    mentionsTitle.setWrapText(true);
    mentionRows.getStyleClass().add("mention-rows");
    mentioned.getStyleClass().add("backlink-list");
    nothing.setText(messages.text("backlinks.none"));
    nothing.getStyleClass().add("inspector-faint");
    nothing.setWrapText(true);
    getChildren().addAll(name, nothing, linked, mentioned);
    show(Optional.empty(), false, LinkedFrom.NONE, Mentioned.NONE);
  }

  /**
   * @param of the name of what the links lead to, if nothing beside the list says it
   * @param inFull whether to show that name, and to say so, if nothing leads there
   */
  public void show(Optional<String> of, boolean inFull, LinkedFrom links, Mentioned places) {
    boolean none = links.rows().isEmpty() && places.rows().isEmpty();
    setInSight(nothing, none);
    setInSight(this, !none || inFull && of.isPresent());
    setInSight(linked, !links.rows().isEmpty());
    setInSight(mentioned, !places.rows().isEmpty());
    name.setText(of.orElse(""));
    name.setVisible(of.isPresent());
    name.setManaged(of.isPresent());
    // Nodes that stay keep the focus.
    if (!links.equals(shown)) {
      showLinks(links);
    }
    if (!places.equals(mentions)) {
      showMentions(places);
    }
  }

  private static void setInSight(Node node, boolean value) {
    node.setVisible(value);
    node.setManaged(value);
  }

  private void showLinks(LinkedFrom links) {
    shown = links;
    title.setText(messages.count("backlinks.title", links.total()));
    rows.getChildren().setAll(links.rows().stream().map(this::row).toList());
    if (links.total() > links.rows().size()) {
      Label more = new Label(messages.count("backlinks.more", links.total() - links.rows().size()));
      more.getStyleClass().add("inspector-faint");
      rows.getChildren().add(more);
    }
  }

  private void showMentions(Mentioned places) {
    // A mention that is a link now leaves the keyboard to the next one.
    List<Button> before = linkButtons();
    int focused =
        before.stream().filter(Node::isFocused).findFirst().map(before::indexOf).orElse(-1);
    mentions = places;
    int others = places.total() - places.rows().size();
    mentionsTitle.setText(
        places.cut()
            ? messages.text("mentions.title.cut", messages.whole(places.total()))
            : messages.count("mentions.title", places.total()));
    mentionRows.getChildren().setAll(places.rows().stream().map(this::row).toList());
    if (others > 0) {
      Label more =
          new Label(
              places.cut()
                  ? messages.text("mentions.more.cut", messages.whole(others))
                  : messages.count("backlinks.more", others));
      more.getStyleClass().add("inspector-faint");
      mentionRows.getChildren().add(more);
    }
    List<Button> now = linkButtons();
    if (focused >= 0 && !now.isEmpty()) {
      now.get(Math.min(focused, now.size() - 1)).requestFocus();
    }
  }

  /** What is listed. */
  public LinkedFrom shown() {
    return shown;
  }

  /** What is listed below the links. */
  public Mentioned mentions() {
    return mentions;
  }

  private Node row(Mentioned.Row row) {
    TextFlow line = new TextFlow();
    line.getStyleClass().add(row.mention().inTitle() ? "mention-title" : "mention-line");
    addText(line, row.before(), "mention-text");
    addText(line, row.words(), "mention-words");
    addText(line, row.after(), "mention-text");
    VBox lines = new VBox();
    lines.getStyleClass().add("backlink-lines");
    if (row.mention().inTitle()) {
      lines.getChildren().addAll(line, line(row.place(), "inspector-faint"));
    } else {
      lines
          .getChildren()
          .addAll(line(row.name(), "backlink-name"), line(row.place(), "inspector-faint"), line);
    }
    String said =
        row.mention().inTitle()
            ? row.name() + ", " + row.place()
            : row.name() + ", " + row.place() + ", " + row.before() + row.words() + row.after();
    Button place =
        button(
            lines,
            said,
            () -> open.accept(row.mention().file().file().path(), row.mention().entry()));
    HBox.setHgrow(place, Priority.ALWAYS);
    if (!row.canBeLinked()) {
      Label reason = new Label(reason(row));
      reason.getStyleClass().addAll("inspector-faint", "mention-reason");
      reason.setWrapText(true);
      place.setAccessibleHelp(reason.getText());
      return new VBox(place, reason);
    }
    Button make = new Button(messages.text("mentions.link"));
    make.getStyleClass().addAll("quiet-button", "mention-link");
    make.setMinWidth(USE_PREF_SIZE);
    make.setAccessibleText(messages.text("mentions.link.of", row.name(), row.place()));
    onPressed(make, () -> mentions.of().ifPresent(target -> link.accept(target, row)));
    HBox both = new HBox(place, make);
    both.getStyleClass().add("mention");
    return both;
  }

  private String reason(Mentioned.Row row) {
    return row.readOnly()
        .map(why -> ReadOnlyTexts.text(why, messages))
        .orElseGet(() ->
            messages.text(
                switch (row.obstacle().orElseThrow()) {
                  case LOG -> "mentions.in-log";
                  case COMMENTED -> "mentions.commented";
                }));
  }

  private static void addText(TextFlow line, String part, String style) {
    if (!part.isEmpty()) {
      Text text = new Text(part);
      text.getStyleClass().add(style);
      line.getChildren().add(text);
    }
  }

  private Node row(LinkedFrom.Row row) {
    String place =
        row.links() == 1
            ? row.place()
            : row.place() + " · " + messages.count("backlinks.links", row.links());
    VBox lines = new VBox();
    lines.getStyleClass().add("backlink-lines");
    lines.getChildren().add(line(row.name(), "backlink-name"));
    lines.getChildren().add(line(place, "inspector-faint"));
    if (!row.line().isEmpty()) {
      Label context = line(row.line(), "backlink-context");
      context.setWrapText(true);
      lines.getChildren().add(context);
    }
    return button(
        lines,
        Stream.of(row.name(), place, row.line())
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(", ")),
        () -> open.accept(row.file(), row.entry()));
  }

  private static Button button(VBox lines, String said, Runnable action) {
    Button button = new RowButton(lines);
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().addAll("quiet-button", "backlink");
    button.setMaxWidth(Double.MAX_VALUE);
    button.setMinWidth(0);
    lines
        .maxWidthProperty()
        .bind(
            Bindings.createDoubleBinding(
                () ->
                    Math.max(
                        0,
                        button.getWidth()
                            - button.getInsets().getLeft()
                            - button.getInsets().getRight()),
                button.widthProperty(),
                button.insetsProperty()));
    button.setAccessibleText(said);
    onPressed(button, action);
    return button;
  }

  /** As high as its lines are once they are wrapped, which a button does not ask for. */
  private static final class RowButton extends Button {
    private final VBox lines;

    RowButton(VBox lines) {
      this.lines = lines;
      setGraphic(lines);
    }

    @Override
    public Orientation getContentBias() {
      return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
      double inside = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
      return snappedTopInset() + lines.prefHeight(inside) + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }

  private static void onPressed(Button button, Runnable action) {
    button.setOnAction(_ -> action.run());
    button.setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER) {
        event.consume();
        action.run();
      }
    });
  }

  private static Label line(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    label.setMinWidth(0);
    return label;
  }

  /** The buttons of the list of links, from the top. */
  public List<Button> buttons() {
    return buttons(rows, "backlink");
  }

  /** The buttons that go to the mentions, from the top. */
  public List<Button> mentionButtons() {
    return buttons(mentionRows, "backlink");
  }

  /** The buttons that make links, from the top. */
  public List<Button> linkButtons() {
    return buttons(mentionRows, "mention-link");
  }

  private static List<Button> buttons(VBox list, String style) {
    return list.getChildren().stream()
        .flatMap(row -> row instanceof Pane pane ? pane.getChildren().stream() : Stream.of(row))
        .filter(node -> node instanceof Button && node.getStyleClass().contains(style))
        .map(Button.class::cast)
        .toList();
  }
}
