package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.PreferencesDocument;

class PreferenceMentionsTest {
  private static final PreferencesDocument DOCUMENT =
      PreferencesDocument.of(
          """
          [tags]
          persistent = ["work", "home"]
          exclude_from_inheritance = ["project"]
          [[tags.group]]
          tags = ["home", "away"]
          [[tags.group]]
          parent = "place"
          tags = ["work", "play"]
          [tags.key]
          work = "w"
          [tags.color]
          "@work" = "red"
          work = "blue"
          [[capture.template]]
          name = "Work"
          target = "ask"
          tags = ["work"]
          keyword = "WAIT"
          [[view]]
          name = "work"
          [[view.block]]
          query = "text:work"
          [[view.block]]
          query = "todo and not (tag:work or tag:home)"
          [[reminder]]
          query = "tag:workshop or todo:WAIT"
          [ical]
          include = "tag:work"
          [ui.journal]
          under_way = "todo:WAIT"
          [[ui.journal.section]]
          name = "Work"
          query = "tag:work and todo:WAIT"
          """
              .getBytes(StandardCharsets.UTF_8));

  @Test
  void namesEveryValueThatHasTheTag() {
    assertEquals(
        List.of(
            "tags.persistent",
            "tags.group[1].tags",
            "tags.key.work",
            "tags.color.work",
            "capture.template[0].tags",
            "view[0].block[1].query",
            "ical.include",
            "ui.journal.section[0].query"),
        PreferenceMentions.ofTag(DOCUMENT, "work"));
    assertEquals(List.of("tags.group[1].parent"), PreferenceMentions.ofTag(DOCUMENT, "place"));
    assertEquals(
        List.of("tags.exclude_from_inheritance"), PreferenceMentions.ofTag(DOCUMENT, "project"));
    assertEquals(
        List.of(
            "capture.template[0].keyword",
            "reminder[0].query",
            "ui.journal.under_way",
            "ui.journal.section[0].query"),
        PreferenceMentions.ofKeyword(DOCUMENT, "WAIT"));
    assertEquals(List.of(), PreferenceMentions.ofTag(DOCUMENT, "Work"));
    assertEquals(List.of(), PreferenceMentions.ofTag(PreferencesDocument.EMPTY, "work"));
  }
}
