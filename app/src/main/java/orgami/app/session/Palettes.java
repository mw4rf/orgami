package orgami.app.session;

import java.util.List;
import java.util.Optional;
import orgami.app.theme.Theme;

/**
 * The palettes that the user has in the folder {@code themes} beside the preferences, and what the
 * stylesheet of the user holds: the windows are dressed again when one of them is another.
 *
 * @param names of all of them, right or wrong, in alphabetical order
 * @param wanted the name that the preferences have
 * @param sheet the address of the stylesheet of that one; empty if it is built in or wrong
 * @param own the text of the stylesheet {@code ui.user_stylesheet}; empty if nothing is read from
 *     it
 */
public record Palettes(
    List<String> names, String wanted, Optional<String> sheet, Optional<String> own) {
  static final Palettes NONE = new Palettes(List.of(), "", Optional.empty(), Optional.empty());

  public Palettes {
    names = List.copyOf(names);
  }

  Palettes with(Optional<String> stylesheet) {
    return new Palettes(names, wanted, sheet, stylesheet);
  }

  /** Returns what the windows know a palette by; empty where that of the layout applies. */
  String shown(String name) {
    if (Theme.palettes().contains(name)) {
      return name;
    }
    return name.equals(wanted) ? sheet.orElse("") : "";
  }

  /** Describes the size only: the names are the user's. */
  @Override
  public String toString() {
    return "Palettes[" + names.size() + "]";
  }
}
