package orgami.app.calendar;

import java.util.List;
import java.util.Optional;
import orgami.app.theme.Tint;
import orgami.engine.index.EntryInfo;

/** Chooses the colour in which a calendar draws an entry. */
@FunctionalInterface
public interface EntryColors {
  Tint of(EntryInfo entry);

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
}
