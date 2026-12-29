package orgami.app.controls;

import orgami.app.model.ListItem.TagMark;
import orgami.app.theme.Tint;

/** A tag, in its colour if the preferences give it one. */
public final class TagPill extends Pill {
  public TagPill() {
    super("tag-pill");
  }

  public void show(TagMark tag) {
    show(tag.name(), tag.tint());
  }

  /** Shows how many tags there was no room for. */
  void showRest(String text) {
    show(text, Tint.NEUTRAL);
  }
}
