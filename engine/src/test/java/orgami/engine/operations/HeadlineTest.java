package orgami.engine.operations;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.parser.SyntaxSettings;

/** The ways to rewrite a headline, on the cases of operations that are written later. */
class HeadlineTest {
  private static final Map<String, OperationCase> CASES = OperationCase.all();

  private static final Map<String, UnaryOperator<Headline>> REWRITES =
      Map.ofEntries(
          entry("priority-add", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-comment", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-crlf", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-empty-title", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-lower-case", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-no-keyword", line -> line.withPriority(Optional.of("B"))),
          entry("priority-add-spaces", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-spaces-no-keyword", line -> line.withPriority(Optional.of("A"))),
          entry("priority-add-trailing-space", line -> line.withPriority(Optional.of("A"))),
          entry("priority-change", line -> line.withPriority(Optional.of("C"))),
          entry("priority-change-in-title", line -> line.withPriority(Optional.of("B"))),
          entry("priority-change-no-space", line -> line.withPriority(Optional.of("B"))),
          entry("priority-change-second-cookie", line -> line.withPriority(Optional.of("C"))),
          entry("priority-number", line -> line.withPriority(Optional.of("12"))),
          entry("priority-remove", line -> line.withPriority(Optional.empty())),
          entry("priority-remove-at-end", line -> line.withPriority(Optional.empty())),
          entry("priority-remove-in-title", line -> line.withPriority(Optional.empty())),
          entry("priority-remove-only-cookie", line -> line.withPriority(Optional.empty())),
          entry("priority-remove-spaces", line -> line.withPriority(Optional.empty())),
          entry("title-accents-crlf", line -> line.withTitle("Été")),
          entry("title-comment", line -> line.withTitle("Run")),
          entry("title-cookie-like", line -> line.withTitle("[#A] Run")),
          entry("title-from-empty", line -> line.withTitle("Run")),
          entry("title-from-empty-bare", line -> line.withTitle("Run")),
          entry("title-no-tags", line -> line.withTitle("Run")),
          entry("title-priority-in-title", line -> line.withTitle("Run")),
          entry("title-replace", line -> line.withTitle("Run far")),
          entry("title-spaces-before", line -> line.withTitle("Run")),
          entry("title-tags-like", line -> line.withTitle("Run :b:")),
          entry("title-tags-like-before-tags", line -> line.withTitle("Run :b:")),
          entry("title-to-empty", line -> line.withTitle("")),
          entry("title-trailing-space-after-tags", line -> line.withTitle("Run")),
          entry("title-trimmed", line -> line.withTitle("  Run   far \t")),
          entry("tags-add", line -> line.withTags(List.of("a", "b"))),
          entry("tags-add-trailing-space", line -> line.withTags(List.of("a"))),
          entry("tags-change-trailing-space", line -> line.withTags(List.of("b"))),
          entry("tags-column-20", line -> line.withTags(List.of("ab", "c"))),
          entry("tags-column-20-long", line -> line.withTags(List.of("a"))),
          entry("tags-column-default-long", line -> line.withTags(List.of("a"))),
          entry("tags-column-minus-20", line -> line.withTags(List.of("ab", "c"))),
          entry("tags-column-minus-20-exact", line -> line.withTags(List.of("a"))),
          entry("tags-column-minus-20-one-short", line -> line.withTags(List.of("a"))),
          entry("tags-duplicate", line -> line.withTags(List.of("a", "a"))),
          entry("tags-empty-tag-in-group", line -> line.withTags(List.of("a", "b"))),
          entry("tags-glued", line -> line.withTags(List.of("b"))),
          entry("tags-not-a-tag-group", line -> line.withTags(List.of("c"))),
          entry("tags-remove", line -> line.withTags(List.of())),
          entry("tags-remove-from-empty-title", line -> line.withTags(List.of())),
          entry("tags-remove-from-keyword-only", line -> line.withTags(List.of())),
          entry("tags-remove-trailing-space", line -> line.withTags(List.of())),
          entry("tags-same-trailing-space", line -> line.withTags(List.of("a"))),
          entry("tags-tab-before", line -> line.withTags(List.of("a", "b"))));

  /** The operations that place the tags of the headlines they change. */
  private static final Set<String> ALIGNING = Set.of("F01", "F02", "F03", "F04", "F17");

  @TestFactory
  Stream<DynamicTest> rewritesAsEmacs() {
    return REWRITES.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .flatMap(rewrite -> {
          OperationCase one = CASES.get(rewrite.getKey());
          return one.profiles().stream()
              .map(profile ->
                  DynamicTest.dynamicTest(
                      one + ", " + profile, () -> rewrites(one, profile, rewrite.getValue())));
        });
  }

  private static void rewrites(OperationCase one, String profile, UnaryOperator<Headline> rewrite) {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    OrgFile before = Harness.file(preferences, one.input());
    int entry = Replay.locate(before, one.steps().getFirst().target().orElseThrow(), 0);
    Headline line = rewrite.apply(headline(before, entry)).aligned(preferences.tags().column());
    OrgFile after = Harness.file(preferences, one.expected(profile));
    assertEquals(headline(after, entry).text(), line.text());
  }

  private static Headline headline(OrgFile file, int entry) {
    return Headline.of(
        file.document().source(),
        file.document().allEntries().get(entry),
        file.settings().syntax());
  }

  /**
   * Every headline with tags that Emacs wrote is where this code puts it: links, wide and combining
   * characters, tabs.
   */
  @Test
  void placesTagsAsEmacs() {
    int seen = 0;
    int widths = 0;
    // The tags of these headlines were placed while COMMENT was not there, or before a time of the
    // title got its second digit.
    Set<String> placedBefore =
        Set.of("todo-commented", "repeat-commented", "repeat-headline-timestamp");
    for (OperationCase one : CASES.values()) {
      if (!ALIGNING.contains(one.feature())) {
        continue;
      }
      for (String profile : one.profiles()) {
        if (placedBefore.contains(one.name()) || one.unchanged()) {
          continue;
        }
        Preferences preferences = Profiles.preferences(profile, one.settings());
        List<String> old = one.input().lines().toList();
        OrgFile after = Harness.file(preferences, one.expected(profile));
        for (int i = 0; i < after.document().allEntries().size(); i++) {
          Headline line = headline(after, i);
          if (line.line().tags().isEmpty() || old.contains(line.text())) {
            continue;
          }
          int tags = line.line().tags().get().start();
          String left = line.text().substring(0, tags).stripTrailing();
          Headline moved = line.changed(left.length(), tags, " \t \t");
          assertEquals(
              line.text(), moved.aligned(preferences.tags().column()).text(), one + profile);
          seen++;
          widths += one.name().startsWith("tags-width-") ? 1 : 0;
        }
      }
    }
    assertTrue(seen >= 50, "headlines: " + seen);
    assertTrue(widths >= 9, "headlines about widths: " + widths);
  }

  /** Read in the source of Org 9.8 ({@code org-todo}); no case has a keyword without title. */
  @Test
  void keywordWithoutTitle() {
    Headline line =
        Headline.of(
            orgami.orgcore.text.SourceText.of("* TODO"),
            orgami.orgcore.parser.OrgParser.parse(
                    orgami.orgcore.text.SourceText.of("* TODO"), SyntaxSettings.DEFAULTS)
                .allEntries()
                .getFirst(),
            SyntaxSettings.DEFAULTS);
    assertEquals("* DONE ", line.withKeyword(Optional.of("DONE")).text());
    assertEquals("* ", line.withKeyword(Optional.empty()).text());
  }
}
