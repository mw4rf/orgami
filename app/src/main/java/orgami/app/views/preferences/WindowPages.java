package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.CommandPalettePreferences;
import orgami.engine.preferences.EditPreferences;
import orgami.engine.preferences.InspectorPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.ViewPreferences;

/**
 * Window: what the main window shows at its start, its inspector and outline, its search and
 * commands.
 */
final class WindowPages {
  private static final InterfacePreferences UI = NONE.ui();

  private WindowPages() {}

  static List<Page> pages() {
    return List.of(start(), inspector(), search());
  }

  private static Page start() {
    return Page.of(
        Category.WINDOW,
        "window/start",
        Block.of(
            "page",
            Field.choice(
                    "ui.start_page",
                    "start-page",
                    InterfacePreferences.StartPage.values(),
                    UI.startPage())
                .atNextStart()),
        Block.of("notices", Field.whole("ui.notices_seconds", UI.noticesSeconds())));
  }

  private static Page inspector() {
    List<String> sections = Field.words(InspectorPreferences.Section.values());
    return Page.of(
        Category.WINDOW,
        "window/inspector",
        Block.of(
            "inspector",
            Field.of(
                "ui.inspector.sections", new Field.Order("inspector-sections", sections), sections),
            Field.flag("ui.inspector.show_source", UI.inspector().showSource())),
        Block.of(
            "outline",
            Field.flag("ui.outline.show_text", UI.outline().showText()),
            Field.whole("ui.outline.body_lines", UI.outline().bodyLines())));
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
            Field.flag("search.preview", search.preview()),
            Field.choice(
                "search.case",
                "search-case",
                SearchPreferences.LetterCase.values(),
                search.letterCase()),
            Field.flag("search.ignore_accents", search.ignoreAccents())),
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
