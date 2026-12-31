package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.PreferencePath;

/** Capture: the tables {@code [capture]} and {@code [[capture.template]]}. */
final class CapturePages {
  private CapturePages() {}

  static List<Page> pages() {
    return List.of(capture(), templates());
  }

  private static Page capture() {
    CapturePreferences defaults = NONE.capture();
    return Page.of(
        Category.CAPTURE,
        "capture/capture",
        Block.of(
            "place",
            Field.choice(
                "capture.suggest",
                "suggest",
                CapturePreferences.Suggestion.values(),
                defaults.suggest()),
            Field.whole("capture.recent_count", defaults.recentCount()),
            Field.choice(
                "capture.position",
                "position",
                CapturePreferences.Position.values(),
                defaults.position()),
            Field.choice(
                "capture.asked_position",
                "position",
                Field.words(CapturePreferences.Position.values()).stream()
                    .filter(word -> !word.equals(CapturePreferences.Position.ASK.word()))
                    .toList(),
                defaults.askedPosition().word())),
        Block.of(
            "start",
            Field.choice("capture.default_template", "default-template", List.of(ABSENT), ABSENT)
                .orNamed(CapturePages::names)
                .orOther(Object::toString, text -> text),
            Field.choice("capture.default_keyword", "default-keyword", List.of(ABSENT), ABSENT)
                .orNamed(context -> List.copyOf(TaskPages.words(context.store())))
                .orOther(Object::toString, text -> text),
            Field.words("capture.default_tags", defaults.defaultTags())),
        Block.of(
            "form",
            Field.flag("capture.show_preview", defaults.showPreview()),
            Field.flag("capture.keep_draft", defaults.keepDraft()),
            Field.choice(
                "capture.after",
                "after-capture",
                CapturePreferences.After.values(),
                defaults.after())));
  }

  /** The names of the templates. */
  private static List<String> names(Context context) {
    return context.store().items(PreferencePath.of("capture", "template")).stream()
        .map(item -> text(item, "name"))
        .filter(name -> !name.isBlank())
        .distinct()
        .toList();
  }

  private static Page templates() {
    List<String> positions = Field.words(CapturePreferences.Position.values());
    CapturePreferences.DateChoice[] dates = CapturePreferences.DateChoice.values();
    return Page.of(
        Category.CAPTURE,
        "capture/templates",
        Block.of(
            "templates",
            ItemList.Kind.of(
                    "template",
                    "capture.template",
                    (item, _) -> text(item, "name"),
                    context ->
                        table(
                            "name",
                            context.messages().text("preferences.new.template"),
                            "target",
                            table("ask", true)),
                    Field.text("template.name", "").asRequired(),
                    Field.text("template.key", ""),
                    Field.of("template.target", new Field.Target(), Map.of()).asRequired(),
                    Field.choice(
                        "template.position",
                        "position",
                        Stream.concat(Stream.of(ABSENT), positions.stream()).toList(),
                        ABSENT),
                    Field.text("template.keyword", ""),
                    Field.words("template.tags", List.of()),
                    Field.choice(
                        "template.scheduled", "date", dates, CapturePreferences.DateChoice.NONE),
                    Field.choice(
                        "template.deadline", "date", dates, CapturePreferences.DateChoice.NONE),
                    Field.of("template.properties", new Field.Pairs(), Map.of()),
                    Field.of("template.body", new Field.Body(), ""))
                .withOrg("org-capture-templates")));
  }
}
