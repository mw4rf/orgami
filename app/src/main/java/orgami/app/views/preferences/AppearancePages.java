package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import java.util.stream.Stream;
import orgami.app.platform.OperatingSystem;
import orgami.app.theme.Faces;
import orgami.app.theme.Theme;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.FontPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.MenuPreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.SidebarPreferences;
import orgami.engine.preferences.StripPreferences;

/**
 * Appearance: the keys of the table {@code [ui]} on the look of the window, {@code [ui.fonts]},
 * {@code [ui.sidebar]}, {@code [ui.menu]} and {@code [ui.strip]}, and those of {@code [dates]}.
 */
final class AppearancePages {
  private static final InterfacePreferences UI = NONE.ui();
  private static final FontPreferences FONTS = UI.fonts();
  private static final DatePreferences DATES = NONE.dates();

  private AppearancePages() {}

  static List<Page> pages() {
    return List.of(theme(), layout(), text(), language(), sidebar());
  }

  private static Page theme() {
    return Page.of(
        Category.APPEARANCE,
        "appearance/theme",
        Block.of(
            "colours",
            Field.choice("ui.theme", "theme", InterfacePreferences.Theme.values(), UI.theme()),
            Field.choice(
                    "ui.palette",
                    "palette",
                    Stream.concat(Stream.of(ABSENT), Theme.palettes().stream()).toList(),
                    ABSENT)
                .orNamed(AppearancePages::ownPalettes)),
        Block.of("stylesheet", Field.text("ui.user_stylesheet", "")));
  }

  private static List<String> ownPalettes(Context context) {
    // One that is written and not there any more is still what the file says.
    Stream<String> written =
        context.store().value(PreferencePath.of("ui", "palette")).stream()
            .filter(String.class::isInstance)
            .map(String.class::cast);
    return Stream.concat(context.palettes().get().stream(), written)
        .filter(name -> !name.equals(ABSENT) && !Theme.palettes().contains(name))
        .distinct()
        .toList();
  }

  private static Page layout() {
    List<String> tabs = Field.words(InterfacePreferences.Tab.values());
    List<String> views = Field.words(InterfacePreferences.HeaderView.values());
    List<String> items = Field.words(InterfacePreferences.StatusItem.values());
    return Page.of(
        Category.APPEARANCE,
        "appearance/layout",
        Block.of(
            "window",
            Field.choice("ui.layout", "layout", InterfacePreferences.Layout.values(), UI.layout()),
            Field.choice(
                "ui.density", "density", InterfacePreferences.Density.values(), UI.density())),
        Block.of(
            "parts",
            Field.of("ui.tabs", new Field.Order("window-tabs", tabs), tabs),
            Field.of("ui.header_views", new Field.Checks("header-views", views), views),
            Field.of("ui.status_items", new Field.Checks("status-items", items), items),
            Field.whole("ui.focus_width", UI.focusWidth())),
        Block.of(
            "menus",
            Field.flag("ui.menu.in_window", UI.menu().inWindow())
                .fitting((field, host) ->
                    host.system() == OperatingSystem.MACOS
                        ? field
                        : field.withHint("hint-none").asUnavailable()),
            Field.choice(
                    "ui.menu.form", "menu-form", MenuPreferences.Form.values(), UI.menu().form())
                .fitting((field, host) ->
                    host.system() == OperatingSystem.MACOS ? field.withHint("hint-macos") : field)),
        Block.of(
            "strip",
            Field.choice(
                "ui.strip.side", "strip-side", StripPreferences.Side.values(), UI.strip().side()),
            Field.flag("ui.strip.on_top", UI.strip().onTop())));
  }

  private static Page text() {
    return Page.of(
        Category.APPEARANCE,
        "appearance/text",
        Block.of(
            "size",
            Field.of("ui.font_scale", new Field.Decimal(), UI.fontScale()),
            Field.of("ui.fonts.editor_scale", new Field.Decimal(), FONTS.editorScale())),
        Block.of(
            "faces",
            face(
                "interface",
                "font-text",
                List.of(ABSENT, FontPreferences.SYSTEM, FontPreferences.SERIF)),
            face("monospace", "font", List.of(ABSENT)),
            face("editor", "font", List.of(ABSENT))),
        Block.of(
            "spacing",
            Field.of("ui.fonts.page_line_spacing", new Field.Decimal(), FONTS.pageLineSpacing()),
            Field.of("ui.fonts.editor_line_spacing", new Field.Decimal(), FONTS.editorLineSpacing())
                .withOrg("line-spacing")));
  }

  /** Offers the families of this system after some words. */
  private static Field face(String key, String set, List<String> words) {
    return Field.choice("ui.fonts." + key, set, words, ABSENT)
        .orNamed(context ->
            Stream.concat(
                    Faces.families().stream(),
                    // One that is not there is still what the file says.
                    context.store().value(PreferencePath.of("ui", "fonts", key)).stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast))
                .filter(name -> !words.contains(name))
                .distinct()
                .toList());
  }

  private static Page language() {
    return Page.of(
        Category.APPEARANCE,
        "appearance/language",
        Block.of(
            "interface",
            Field.choice(
                    "ui.language",
                    "language",
                    InterfacePreferences.Language.values(),
                    UI.language())
                .atNextStart()),
        Block.of(
            "dates",
            Field.choice(
                "dates.format", "date-format", DatePreferences.Format.values(), DATES.format()),
            Field.choice("dates.clock", "clock", DatePreferences.Clock.values(), DATES.clock())
                .withOrg("org-agenda-timegrid-use-ampm"),
            Field.flag("dates.relative", DATES.relative()),
            Field.whole("dates.past_days_counted", DATES.pastDaysCounted())),
        Block.of(
            "typed",
            Field.flag("dates.prefer_future", DATES.preferFuture())
                .withOrg("org-read-date-prefer-future"),
            Field.choice(
                "dates.start_on", "start-on", DatePreferences.StartOn.values(), DATES.startOn()),
            Field.of(
                "dates.shortcuts",
                new Field.Order("date-shortcut", Field.words(DatePreferences.Shortcut.values())),
                List.of())));
  }

  private static Page sidebar() {
    List<String> groups = Field.words(SidebarPreferences.Group.values());
    List<String> marks = Field.words(SidebarPreferences.MonthMark.values());
    return Page.of(
        Category.APPEARANCE,
        "appearance/sidebar",
        Block.of(
            "content",
            Field.of(
                "ui.sidebar.groups",
                new Field.Order("sidebar-groups", groups),
                UI.sidebar().groups().stream().map(SidebarPreferences.Group::word).toList()),
            Field.choice(
                "ui.sidebar.notes",
                "notes-layout",
                SidebarPreferences.NotesLayout.values(),
                UI.sidebar().notes()),
            Field.flag("ui.sidebar.show_counts", UI.sidebar().showCounts()),
            Field.whole("ui.sidebar.recent_count", UI.sidebar().recentCount()),
            Field.choice(
                "ui.sidebar.categories_order",
                "categories-order",
                SidebarPreferences.CategoriesOrder.values(),
                UI.sidebar().categoriesOrder()),
            Field.of("ui.sidebar.month_marks", new Field.Checks("month-marks", marks), marks)),
        Block.of(
            "place",
            Field.choice(
                "ui.sidebar.side",
                "sidebar-side",
                SidebarPreferences.Side.values(),
                UI.sidebar().side())));
  }
}
