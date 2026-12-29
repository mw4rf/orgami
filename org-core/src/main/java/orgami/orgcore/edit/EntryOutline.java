package orgami.orgcore.edit;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.StructureDigest.Planning;

/**
 * The structure of an entry without its child entries: that of {@link StructureDigest.EntryDigest}
 * without the hash of the text, so that it can be stated before the new text exists. An operation
 * takes the outline of the entry as it is and changes the parts it means to change.
 *
 * @param priority the cookie, brackets included, wherever it is
 */
public record EntryOutline(
    int level,
    Optional<String> keyword,
    Optional<String> priority,
    boolean commented,
    String title,
    List<String> tags,
    List<Planning> planning,
    BodyOutline body) {
  public EntryOutline {
    tags = List.copyOf(tags);
    planning = List.copyOf(planning);
  }

  public EntryOutline withLevel(int newLevel) {
    return new EntryOutline(newLevel, keyword, priority, commented, title, tags, planning, body);
  }

  public EntryOutline withKeyword(Optional<String> newKeyword) {
    return new EntryOutline(level, newKeyword, priority, commented, title, tags, planning, body);
  }

  public EntryOutline withPriority(Optional<String> newPriority) {
    return new EntryOutline(level, keyword, newPriority, commented, title, tags, planning, body);
  }

  /** Changes the title; the word that comments the entry out is not part of it. */
  public EntryOutline withTitle(String newTitle) {
    return new EntryOutline(level, keyword, priority, commented, newTitle, tags, planning, body);
  }

  public EntryOutline withCommented(boolean newCommented) {
    return new EntryOutline(level, keyword, priority, newCommented, title, tags, planning, body);
  }

  public EntryOutline withTags(List<String> newTags) {
    return new EntryOutline(level, keyword, priority, commented, title, newTags, planning, body);
  }

  public EntryOutline withPlanning(List<Planning> newPlanning) {
    return new EntryOutline(level, keyword, priority, commented, title, tags, newPlanning, body);
  }

  public EntryOutline withBody(BodyOutline newBody) {
    return new EntryOutline(level, keyword, priority, commented, title, tags, planning, newBody);
  }

  /** Describes the level and the body only. */
  @Override
  public String toString() {
    return "EntryOutline[level=" + level + ", body=" + body + "]";
  }
}
