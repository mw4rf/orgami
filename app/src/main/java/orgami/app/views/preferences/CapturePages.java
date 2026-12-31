package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import orgami.engine.preferences.CapturePreferences;

/** Capture: the tables {@code [capture]} and {@code [[capture.template]]}. */
final class CapturePages {
  private CapturePages() {}

  static List<Page> pages() {
    return List.of(capture(), templates());
  }

  private static Page capture() {
    return Page.of(
        Category.CAPTURE,
        "capture/capture",
        Block.of(
            "place",
            Field.choice(
                "capture.position",
                "position",
                CapturePreferences.Position.values(),
                NONE.capture().position())));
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
