package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code command_palette}: the field that finds actions, views, files and entries.
 *
 * @param rows how many lines are in sight at most
 * @param show what it finds, in the order in which it lists it, each once
 */
public record CommandPalettePreferences(int rows, List<Group> show) {
  public static final CommandPalettePreferences DEFAULTS =
      new CommandPalettePreferences(10, List.of(Group.values()));

  public CommandPalettePreferences {
    show = List.copyOf(show);
  }

  /** What a line leads to, in the usual order. */
  public enum Group implements PreferenceWord {
    ACTIONS("actions"),
    VIEWS("views"),
    FILES("files"),
    ENTRIES("entries");

    private final String word;

    Group(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
