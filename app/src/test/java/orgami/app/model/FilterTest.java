package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.TagFilter.Step;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.text.SourceText;

class FilterTest {
  private static final Messages ENGLISH = Messages.load(Language.ENGLISH);
  private static final Messages FRENCH = Messages.load(Language.FRENCH);

  private final Preferences preferences = SampleAgenda.preferences();

  private String query(Filter filter, String query, boolean agenda) {
    ViewPreferences view =
        new ViewPreferences(
            "v",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    query,
                    agenda ? Optional.of(NamedSpan.DAY) : Optional.empty(),
                    NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));
    return filter.in(view, preferences).blocks().getFirst().query();
  }

  private static Filter tags(boolean any, List<String> tags, List<String> without) {
    return Filter.NONE.with(new TagFilter(any, tags, without));
  }

  @Test
  void itNarrowsTheQueryOfEveryKindOfBlock() {
    Filter filter = tags(false, List.of("b", "a"), List.of("c")).toggleCategory("My cat");

    assertEquals(
        "(done or tag:x) and cat:\"My cat\" and tag:a and tag:b and not tag:c",
        query(filter, "done or tag:x", false));
    assertEquals(
        "done and (tag:a or tag:b) and not tag:c and not tag:d",
        query(tags(true, List.of("a", "b"), List.of("c", "d")), "done", false));
    assertEquals("tag:a", query(tags(true, List.of("a"), List.of()), "", true));
    assertEquals("not tag:a", query(tags(true, List.of(), List.of("a")), "", true));
    // What is wrong with a query is said, not hidden by the filter.
    assertEquals("(", query(filter, "(", false));
  }

  @Test
  void chosenAgainAnItemIsTakenOff() {
    TagFilter one = TagFilter.NONE.after(Step.ALONE, "t");
    Filter filter = Filter.NONE.toggleCategory("a").toggleCategory("b").with(one);
    assertEquals(List.of("b", "t"), filter.names(ENGLISH));
    assertEquals(Filter.NONE, filter.toggleCategory("b").with(one.after(Step.ALONE, "t")));
    ViewPreferences view = SampleAgenda.view("Waiting");
    assertSame(view, Filter.NONE.in(view, preferences));
    assertSame(view, tags(true, List.of(), List.of()).in(view, preferences));
  }

  @Test
  void eachStepChangesOneTag() {
    TagFilter two = TagFilter.NONE.after(Step.ALONE, "b").after(Step.ADD, "a");
    assertEquals(new TagFilter(false, List.of("a", "b"), List.of()), two);
    assertEquals(new TagFilter(false, List.of("b"), List.of()), two.after(Step.ADD, "a"));

    TagFilter without = two.matching(true).after(Step.LEAVE_OUT, "a");
    assertEquals(new TagFilter(true, List.of("b"), List.of("a")), without);
    assertEquals(two.matching(true), without.after(Step.ADD, "a"));
    assertEquals(new TagFilter(true, List.of("b"), List.of()), without.after(Step.LEAVE_OUT, "a"));
    // One tag alone, whatever there was; the choice between all and any is another thing.
    assertEquals(new TagFilter(true, List.of("b"), List.of()), without.after(Step.ALONE, "b"));
    assertEquals(new TagFilter(true, List.of(), List.of()), without.cleared());
  }

  @Test
  void theWordsSayWhatTheQueryAsks() {
    TagFilter all = new TagFilter(false, List.of("a", "b", "c"), List.of("d"));
    assertEquals("a, b and c, without d", all.words(ENGLISH));
    assertEquals("a, b et c, sans d", all.words(FRENCH));
    TagFilter any = new TagFilter(true, List.of("a", "b"), List.of("c", "d", "e"));
    assertEquals("a or b, without c, d or e", any.words(ENGLISH));
    assertEquals("a ou b, sans c, d ni e", any.words(FRENCH));
    assertEquals("without c", new TagFilter(true, List.of(), List.of("c")).words(ENGLISH));
    assertEquals("", TagFilter.NONE.words(ENGLISH));
  }

  /**
   * The entries of a view under a filter are those that the words name: with random entries, groups
   * and filters, against the evaluation of each tag alone.
   */
  @Test
  void aFilterShowsWhatItsWordsName() {
    Random random = new Random(23);
    List<String> names = List.of("a", "b", "c", "d", "e", "g", "h");
    int found = 0;
    for (int run = 0; run < 300; run++) {
      StringBuilder text = new StringBuilder();
      if (random.nextBoolean()) {
        text.append("#+TAGS: [ g : a h ] [ h : b c ]\n");
      }
      for (int i = 0; i < 12; i++) {
        List<String> some = some(names, random, 3);
        text.append("*".repeat(1 + random.nextInt(3))).append(" E").append(i);
        text.append(some.isEmpty() ? "" : " :" + String.join(":", some) + ":").append("\n");
      }
      FileOutline file =
          FileOutline.of(
              new SettingsReader(preferences)
                  .read(Path.of("x.org"), SourceText.of(text.toString())));
      TagFilter filter =
          new TagFilter(random.nextBoolean(), some(names, random, 4), some(names, random, 3));

      List<Set<String>> chosen =
          filter.tags().stream().map(tag -> shown(file, "tag:" + tag, Filter.NONE)).toList();
      Set<String> expected = shown(file, "not done", Filter.NONE);
      if (filter.any() && !chosen.isEmpty()) {
        expected.retainAll(chosen.stream().flatMap(Set::stream).collect(Collectors.toSet()));
      } else {
        chosen.forEach(expected::retainAll);
      }
      filter.without().forEach(tag -> expected.removeAll(shown(file, "tag:" + tag, Filter.NONE)));

      Set<String> shown = shown(file, "not done", Filter.NONE.with(filter));
      assertEquals(expected, shown, () -> filter.words(ENGLISH) + "\n" + text);
      // The same query written by hand.
      String written =
          Stream.of(
                  Stream.of("not done"),
                  filter.tags().isEmpty()
                      ? Stream.<String>empty()
                      : Stream.of(
                          filter.tags().stream()
                              .map(tag -> "tag:" + tag)
                              .collect(
                                  Collectors.joining(filter.any() ? " or " : " and ", "(", ")"))),
                  filter.without().stream().map(tag -> "not tag:" + tag))
              .flatMap(part -> part)
              .collect(Collectors.joining(" and "));
      assertEquals(shown(file, written, Filter.NONE), shown, written);
      found += shown.size();
    }
    assertTrue(found > 300, "" + found);
  }

  private static List<String> some(List<String> names, Random random, int most) {
    return random
        .ints(random.nextInt(most + 1), 0, names.size())
        .mapToObj(names::get)
        .distinct()
        .toList();
  }

  private Set<String> shown(FileOutline file, String query, Filter filter) {
    ViewPreferences view =
        new ViewPreferences(
            "v",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    query,
                    Optional.empty(),
                    NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));
    return new ViewEvaluator(preferences, WorkspaceAgenda.of(List.of(file), preferences.agenda()))
        .evaluate(filter.in(view, preferences), List.of(file), SampleAgenda.TODAY).blocks().stream()
            .flatMap(block -> block.groups().stream())
            .flatMap(group -> group.rows().stream())
            .map(row -> row.entry().title())
            .collect(Collectors.toCollection(TreeSet::new));
  }
}
