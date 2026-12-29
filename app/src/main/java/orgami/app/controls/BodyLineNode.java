package orgami.app.controls;

import orgami.app.model.ListItem.BodyLine;

/** The node of a line of text under an entry. It is read and not selected. */
final class BodyLineNode extends ListLine {
  private final InlineTitle text = new InlineTitle();
  private BodyLine item;
  private RowLayout layout;

  BodyLineNode() {
    super("body-line");
    getChildren().add(text);
  }

  BodyLine item() {
    return item;
  }

  void place(RowLayout layout) {
    if (!layout.equals(this.layout)) {
      this.layout = layout;
      requestLayout();
    }
  }

  void show(BodyLine item, RowLayout layout) {
    this.item = item;
    this.layout = layout;
    text.show(item.text());
    setAccessibleText(item.plain());
    requestLayout();
  }

  @Override
  protected void layoutChildren() {
    double x = layout.disclosureX(item.depth()) + RowLayout.DISCLOSURE_WIDTH + RowLayout.TREE_GAP;
    text.resizeRelocate(x, 0, Math.max(0, layout.width() - RowLayout.PADDING - x), getHeight());
  }
}
