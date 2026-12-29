package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.oracle.EntriesDump;
import orgami.engine.preferences.TypedProperty;

/** Each entry means what it means to Emacs: every line of every block of every dump of entries. */
class EntriesDumpTest {
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.EntriesDump#all")
  void entriesAreThoseOfEmacs(EntriesDump dump) {
    FileOutline outline = FileOutline.of(dump.file());
    List<String> properties =
        dump.properties()
            .orElseGet(() ->
                outline.file().settings().properties().stream()
                    .filter(TypedProperty::inherit)
                    .map(TypedProperty::key)
                    .toList());

    assertEquals(
        dump.entries().stream().map(block -> String.join("\n", block)).toList(),
        outline.entries().stream()
            .map(entry -> String.join("\n", lines(entry, properties, !dump.isFixture())))
            .toList());
  }

  /** So that a change of the reader cannot make the comparison empty. */
  @Test
  void theDumpsHaveEntries() {
    int blocks = EntriesDump.all().stream().mapToInt(dump -> dump.entries().size()).sum();

    assertEquals(true, blocks > 500, "blocks: " + blocks);
  }

  private static List<String> lines(EntryInfo entry, List<String> properties, boolean values) {
    List<String> lines = new ArrayList<>();
    lines.add("entry: " + (entry.line() + 1));
    entry.keyword().ifPresent(keyword -> lines.add(EntriesDump.line("keyword", keyword)));
    entry.state().ifPresent(state -> lines.add("state: " + state.name().toLowerCase(Locale.ROOT)));
    lines.add(EntriesDump.line("category", entry.category()));
    lines.add("priority: " + entry.prioritySortValue());
    addTags(lines, "tags", entry.ownTags());
    addTags(lines, "inherited-tags", entry.inheritedTags());
    if (entry.archived()) {
      lines.add("archived: yes");
    }
    if (entry.commented()) {
      lines.add("commented: yes");
    }
    for (String name : properties) {
      entry
          .property(name)
          .ifPresent(value -> {
            int line = value.holder().map(holder -> holder.line() + 1).orElse(0);
            String text = values ? value.text() : "";
            lines.add(
                EntriesDump.line("property", (name + " " + line + " " + text).stripTrailing()));
          });
    }
    return lines;
  }

  private static void addTags(List<String> lines, String name, List<String> tags) {
    if (!tags.isEmpty()) {
      lines.add(EntriesDump.line(name, ":" + String.join(":", tags) + ":"));
    }
  }
}
