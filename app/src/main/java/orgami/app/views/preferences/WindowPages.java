package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.CommandPalettePreferences;
import orgami.engine.preferences.EditPreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.ViewPreferences;

/**
 * Window: what the main window shows at its start, its inspector and outline, its search and
 * commands. The category is not shown without a page.
 */
final class WindowPages {
  private WindowPages() {}

  static List<Page> pages() {
    return List.of(search());
  }

  private static Page search() {
    SearchPreferences search = NONE.search();
    CommandPalettePreferences palette = NONE.commandPalette();
    EditPreferences edit = NONE.edit();
    List<String> groups = Field.words(CommandPalettePreferences.Group.values());
    return Page.of(
        Category.WINDOW,
        "window/search",
        Block.of(
            "search",
            Declaring.groupBy("search.group_by", ViewPreferences.NamedGroup.NONE),
            Field.choice(
                "search.kind", "search-kind", SearchPreferences.Kind.values(), search.kind()),
            Field.flag("search.preview", search.preview())),
        Block.of(
            "palette",
            Field.of("command_palette.show", new Field.Order("palette-groups", groups), groups),
            Field.whole("command_palette.rows", palette.rows())),
        Block.of(
            "changes",
            Field.choice(
                "edit.confirm_delete",
                "confirm-delete",
                EditPreferences.ConfirmDelete.values(),
                edit.confirmDelete()),
            Field.whole("edit.undo_levels", edit.undoLevels())));
  }
}
