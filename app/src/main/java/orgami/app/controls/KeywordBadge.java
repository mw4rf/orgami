package orgami.app.controls;

import orgami.app.model.ListItem.KeywordMark;

/** The keyword of an entry in its colour. */
public final class KeywordBadge extends Pill {
  public KeywordBadge() {
    super("keyword-badge");
  }

  public void show(KeywordMark keyword) {
    show(keyword.word(), keyword.tint());
  }
}
