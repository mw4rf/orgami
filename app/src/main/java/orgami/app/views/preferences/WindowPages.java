package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.InspectorPreferences;
import orgami.engine.preferences.InterfacePreferences;

/**
 * Window: what the main window shows at its start, its inspector and outline, its search and
 * commands.
 */
final class WindowPages {
  private static final InterfacePreferences UI = NONE.ui();

  private WindowPages() {}

  static List<Page> pages() {
    return List.of(start(), inspector());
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
}
