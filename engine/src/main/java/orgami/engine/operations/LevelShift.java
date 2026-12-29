package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Gives headlines another number of stars, as {@code org-promote} and {@code org-demote} do: the
 * tags of each go to their column, and the text goes with the title if the preferences indent it.
 *
 * <p>Several levels are passed one at a time, as {@code org-paste-subtree} does: the text may stop
 * on the way (oracle {@code refile-adapt-indentation-shallower}).
 */
final class LevelShift {
  private final PlanBuilder plan;
  private final Document document;
  private final SyntaxSettings syntax;
  private final Preferences preferences;

  LevelShift(PlanBuilder plan, SyntaxSettings syntax, Preferences preferences) {
    this.plan = plan;
    this.document = plan.document();
    this.syntax = syntax;
    this.preferences = preferences;
  }

  /** Brings an entry to another level by one command, which may pass two levels. */
  void to(int entry, int level) {
    pass(entry, List.of(level));
  }

  /** Adds stars to a headline, or removes some, one after the other. */
  void by(int entry, int difference) {
    List<Integer> levels = new ArrayList<>();
    int level = document.allEntries().get(entry).level();
    for (int i = 0; i < Math.abs(difference); i++) {
      level += Integer.signum(difference);
      levels.add(level);
    }
    pass(entry, levels);
  }

  /** Puts the tags of a headline in their column, whatever its level. */
  void align(int entry) {
    pass(entry, List.of());
  }

  private void pass(int index, List<Integer> levels) {
    Entry entry = document.allEntries().get(index);
    Headline old = Headline.of(document.source(), entry, syntax);
    Headline line = levels.isEmpty() ? old.aligned(column()) : old;
    for (int level : levels) {
      line = line.changed(0, line.line().level(), "*".repeat(level)).aligned(column());
    }
    if (!levels.isEmpty()) {
      EntryOutline outline = plan.outline(index).withLevel(levels.getLast());
      plan.outline(index, _ -> outline);
    }
    if (!line.text().equals(old.text())) {
      plan.headline(index, line);
    }
    if (!levels.isEmpty() && preferences.format().adaptIndentation()) {
      BodyIndentation body = new BodyIndentation(document, entry, preferences.format());
      int level = entry.level();
      for (int next : levels) {
        body.shift(next - level, next);
        level = next;
      }
      body.write(plan, index);
    }
  }

  private int column() {
    return preferences.tags().column();
  }
}
