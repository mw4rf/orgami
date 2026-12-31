package orgami.app.calendar;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.theme.Tint;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.TodoKeywords;

/** Chooses the colour in which a calendar draws an entry. */
@FunctionalInterface
public interface EntryColors {
  /** The hues of the priorities, the highest first. */
  List<String> PRIORITIES = List.of("red", "orange", "blue", "teal");

  Tint of(EntryInfo entry);

  /** Returns the colours that the preferences ask for. */
  static EntryColors of(Preferences preferences) {
    return switch (preferences.agenda().colorBy()) {
      case CATEGORY -> byCategory(preferences.agenda().categoryColors());
      case KEYWORD -> byKeyword();
      case TAG -> byTag(preferences.tags().colors());
      case PRIORITY -> byPriority();
      case FILE -> byFile();
      case NONE -> _ -> Tint.NEUTRAL;
    };
  }

  /**
   * Gives each category one of the hues of the stylesheet, always the same one. Two categories may
   * share a hue. Gray is left out, as it is the colour of what is done.
   */
  static EntryColors byCategory() {
    return byCategory(Map.of());
  }

  /**
   * The same, but the categories of the preferences have the colours given there, unless the text
   * is no colour.
   */
  static EntryColors byCategory(Map<String, String> colors) {
    return entry ->
        Tint.of(Optional.ofNullable(colors.get(entry.category())), hue(entry.category()));
  }

  private static Tint hue(String name) {
    List<String> hues = Tint.hues().stream().filter(hue -> !hue.equals("gray")).toList();
    return Tint.of(
        Optional.of(hues.get(Math.floorMod(name.hashCode(), hues.size()))), Tint.NEUTRAL);
  }

  /**
   * Gives each file one of the hues, by its name without the extension: that of the category that
   * its entries have when the file states none.
   */
  static EntryColors byFile() {
    return entry -> {
      String name = entry.file().path().getFileName().toString();
      int end = name.lastIndexOf('.');
      return hue(end > 0 ? name.substring(0, end) : name);
    };
  }

  /**
   * Gives an entry the colour of the priority written in its title: red for the highest, then
   * {@link #PRIORITIES} in turn, and the last one for all those below. The others have none.
   */
  static EntryColors byPriority() {
    return entry ->
        entry
            .priority()
            .map(priority -> {
              int rank = priority - entry.file().settings().priorities().highest();
              int place = Math.clamp(rank, 0, PRIORITIES.size() - 1);
              return Tint.of(Optional.of(PRIORITIES.get(place)), Tint.NEUTRAL);
            })
            .orElse(Tint.NEUTRAL);
  }

  /** Gives an entry the colour that its state has in the lists. */
  static EntryColors byKeyword() {
    return entry -> entry.keyword().map(word -> tint(entry, word)).orElse(Tint.NEUTRAL);
  }

  private static Tint tint(EntryInfo entry, String word) {
    TodoKeywords keywords = entry.file().settings().keywords();
    return Tint.of(keywords.settings(word).color(), keywords.isDone(word) ? Tint.DONE : Tint.OPEN);
  }

  /**
   * Gives an entry the colour of its first tag that has one: its own tags come first, then those of
   * its nearest ancestor.
   */
  static EntryColors byTag(Map<String, String> colors) {
    return entry ->
        Stream.concat(entry.ownTags().stream(), entry.inheritedTags().reversed().stream())
            .flatMap(tag -> Optional.ofNullable(colors.get(tag)).stream())
            .map(color -> Tint.of(Optional.of(color), Tint.NEUTRAL))
            .filter(tint -> !tint.equals(Tint.NEUTRAL))
            .findFirst()
            .orElse(Tint.NEUTRAL);
  }
}
