package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.StartupPreferences;

/** Editor: the tables {@code [editor]} and {@code [startup]}. */
final class EditorPages {
  private static final EditorPreferences EDITOR = NONE.editor();

  private EditorPages() {}

  static List<Page> pages() {
    return List.of(text(), keys(), display());
  }

  private static Page text() {
    return Page.of(
        Category.EDITOR,
        "editor/text",
        Block.of(
            "opening",
            Field.choice(
                    "startup.folded",
                    "folding",
                    StartupPreferences.Folding.values(),
                    NONE.startup().folded())
                .withOrg("org-startup-folded"),
            Field.flag("editor.fold_drawers", EDITOR.foldDrawers())
                .withOrg("org-cycle-hide-drawer-startup"),
            Field.flag("editor.fold_blocks", EDITOR.foldBlocks())
                .withOrg("org-cycle-hide-block-startup")),
        Block.of(
            "typing",
            Field.flag("editor.continue_lists", EDITOR.continueLists()),
            Field.choice(
                "editor.enter_on_empty_item",
                "empty-item",
                EditorPreferences.EmptyItem.values(),
                EDITOR.enterOnEmptyItem()),
            Field.flag("editor.tab_indents_lists", EDITOR.tabIndentsLists()),
            Field.choice(
                    "editor.tab_writes",
                    "tab-writes",
                    EditorPreferences.TabWrites.values(),
                    EDITOR.tabWrites())
                .withOrg("indent-tabs-mode"),
            Field.flag("editor.auto_pair", EDITOR.autoPair()).withOrg("electric-pair-mode")),
        Block.of(
            "links",
            Field.flag("editor.return_follows_link", EDITOR.returnFollowsLink())
                .withOrg("org-return-follows-link"),
            Field.flag("editor.click_follows_link", EDITOR.clickFollowsLink())
                .withOrg("org-mouse-1-follows-link"),
            Field.flag("editor.paste_address_as_link", EDITOR.pasteAddressAsLink()),
            Field.flag("editor.click_checks_boxes", EDITOR.clickChecksBoxes())),
        Block.of(
            "saving",
            Field.flag("editor.save_on_focus_loss", EDITOR.saveOnFocusLoss()),
            Field.whole("editor.autosave_seconds", EDITOR.autosaveSeconds())));
  }

  private static Page keys() {
    return Page.of(
        Category.EDITOR,
        "editor/keys",
        Block.of(
            "keymap",
            Field.choice(
                "editor.keymap", "keymap", EditorPreferences.Keymap.values(), EDITOR.keymap())),
        Block.of(
            "emacs-vim",
            Field.choice(
                    "editor.search_case",
                    "search-case",
                    EditorPreferences.SearchCase.values(),
                    EDITOR.searchCase())
                .withOrg("case-fold-search"),
            Field.flag("editor.kills_to_clipboard", EDITOR.killsToClipboard())
                .withOrg("select-enable-clipboard")));
  }

  private static Page display() {
    return Page.of(
        Category.EDITOR,
        "editor/display",
        Block.of(
            "lines",
            Field.flag("editor.wrap", EDITOR.wrap()).withOrg("truncate-lines"),
            Field.whole("editor.text_width", EDITOR.textWidth()),
            Field.choice(
                    "editor.line_numbers",
                    "line-numbers",
                    EditorPreferences.LineNumbers.values(),
                    EDITOR.lineNumbers())
                .withOrg("display-line-numbers"),
            Field.flag("editor.highlight_current_line", EDITOR.highlightCurrentLine())
                .withOrg("hl-line-mode")),
        Block.of(
            "caret",
            Field.choice("editor.caret", "caret", EditorPreferences.Caret.values(), EDITOR.caret())
                .withOrg("cursor-type"),
            Field.flag("editor.caret_blink", EDITOR.caretBlink()).withOrg("blink-cursor-mode")),
        Block.of(
            "colours",
            Field.flag("editor.level_colors", EDITOR.levelColors()),
            Field.flag("editor.hide_leading_stars", EDITOR.hideLeadingStars())
                .withOrg("org-hide-leading-stars"),
            Field.flag("editor.fade_done_headlines", EDITOR.fadeDoneHeadlines())
                .withOrg("org-fontify-done-headline"),
            Field.flag("editor.highlight_code", EDITOR.highlightCode())
                .withOrg("org-src-fontify-natively")),
        Block.of(
            "images",
            Field.choice(
                    "editor.inline_images",
                    "images",
                    EditorPreferences.InlineImages.values(),
                    EDITOR.inlineImages())
                .withOrg("org-startup-with-link-previews", "org-startup-with-inline-images"),
            Field.whole("editor.image_width", EDITOR.imageWidth())
                .withOrg("org-image-actual-width")));
  }
}
