package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.StartupPreferences;

/** Editor: the tables {@code [editor]} and {@code [startup]}. */
final class EditorPages {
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
                .withOrg("org-startup-folded")));
  }

  private static Page keys() {
    return Page.of(
        Category.EDITOR,
        "editor/keys",
        Block.of(
            "keymap",
            Field.choice(
                "editor.keymap",
                "keymap",
                EditorPreferences.Keymap.values(),
                NONE.editor().keymap())));
  }

  private static Page display() {
    return Page.of(
        Category.EDITOR,
        "editor/display",
        Block.of(
            "images",
            Field.choice(
                    "editor.inline_images",
                    "images",
                    EditorPreferences.InlineImages.values(),
                    NONE.editor().inlineImages())
                .withOrg("org-startup-with-link-previews", "org-startup-with-inline-images")));
  }
}
