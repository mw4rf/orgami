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
  Tint of(EntryInfo entry);

  /** Returns the colours that the preferences ask for. */
  static EntryColors of(Preferences preferences) {
    return switch (preferences.agenda().colorBy()) {
      case CATEGORY -> byCategory();
      case KEYWORD -> byKeyword();
      case TAG -> byTag(preferences.tags().colors());
    };
  }

  /**
   * Gives each category one of the hues of the stylesheet, always the same one. Two categories may
   * share a hue. Gray is left out, as it is the colour of what is done.
   */
  static EntryColors byCategory() {
    List<String> hues = Tint.hues().stream().filter(hue -> !hue.equals("gray")).toList();
    return entry ->
        Tint.of(
            Optional.of(hues.get(Math.floorMod(entry.category().hashCode(), hues.size()))),
            Tint.NEUTRAL);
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
