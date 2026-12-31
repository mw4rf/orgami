package orgami.app.shell;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import orgami.app.testing.TestWorkspace;

/**
 * Every way to ask of plan/UI.md §4, with the entries that it finds on 2026-12-02 in the invented
 * files of {@link #write}: one table for the search of all the layouts.
 */
final class SearchQueries {
  /** The preferences that the table needs. */
  static final String PREFERENCES =
      """
      [[property]]
      key = "Size"
      type = "integer"
      [[todo.sequence]]
      active = ["TODO", "WAIT"]
      done = ["DONE"]
      """;

  private static final String GARDEN =
      """
      #+CATEGORY: Garden
      * TODO [#A] Seeds :shop:
      SCHEDULED: <2026-12-02 Wed>
      :PROPERTIES:
      :Size: 3
      :END:
      ** Labels
      * TODO [#B] Greenhouse
      DEADLINE: <2026-12-05 Sat>
      :PROPERTIES:
      :Size: 12
      :END:
      The seeds must stay dry.
      * DONE Spade :shop:
      CLOSED: [2026-11-28 Sat 10:00]
      * Visit
      <2026-12-03 Thu 14:00-15:30>
      """;

  private static final String HOUSE =
      """
      #+CATEGORY: House
      * TODO Door :shop:
      * WAIT Plumber
      DEADLINE: <2026-12-01 Tue>
      * Notes on "ratio:two"
      """;

  /** A query, and the titles of what it finds in any order. */
  record Asked(String query, List<String> titles) {}

  /** A query that is not valid, with what is said of it. */
  record Refused(String query, String problem) {}

  private SearchQueries() {}

  static void write(TestWorkspace files) {
    files.write("garden.org", GARDEN);
    files.write("house.org", HOUSE);
  }

  private static Asked asked(String query, String... titles) {
    return new Asked(query, Stream.of(titles).sorted().toList());
  }

  static List<Asked> all() {
    String ratio = "Notes on \"ratio:two\"";
    return new ArrayList<>(
        List.of(
            asked("seeds", "Seeds", "Greenhouse"),
            asked("SEEDS dry", "Greenhouse"),
            asked("todo:any", "Seeds", "Greenhouse", "Spade", "Door", "Plumber"),
            asked("todo:none", "Labels", "Visit", ratio),
            asked("todo:active", "Seeds", "Greenhouse", "Door", "Plumber"),
            asked("todo:done", "Spade"),
            asked("todo:WAIT", "Plumber"),
            asked("done", "Spade"),
            asked("tag:shop", "Seeds", "Labels", "Spade", "Door"),
            asked("cat:House", "Door", "Plumber", ratio),
            asked("prio:A", "Seeds"),
            asked("prio:>=A todo:any", "Seeds"),
            asked("prio:<B or prio:A", "Seeds"),
            asked("prop:Size", "Seeds", "Greenhouse"),
            asked("prop:Size=3", "Seeds"),
            asked("prop:Size!=3", "Greenhouse"),
            asked("prop:Size<12", "Seeds"),
            asked("prop:Size<=12", "Seeds", "Greenhouse"),
            asked("prop:Size>3", "Greenhouse"),
            asked("prop:Size>=3", "Seeds", "Greenhouse"),
            asked("prop:Size~2", "Greenhouse"),
            asked("sched:today", "Seeds"),
            asked("sched:any", "Seeds"),
            asked("dead:<+7d", "Greenhouse", "Plumber"),
            asked("dead:2026-12-05", "Greenhouse"),
            asked("dead:2026-12", "Greenhouse", "Plumber"),
            asked("closed:last-month", "Spade"),
            asked("closed:2026", "Spade"),
            asked("date:this-week", "Seeds", "Greenhouse", "Visit", "Plumber"),
            asked("date:2026-12-02..2026-12-03", "Seeds", "Visit"),
            asked("date:>today", "Greenhouse", "Visit"),
            asked("todo:any date:none", "Spade", "Door"),
            asked("file:house", "Door", "Plumber", ratio),
            asked("tag:shop and not done", "Seeds", "Labels", "Door"),
            asked("done or prio:A", "Spade", "Seeds"),
            asked("cat:House (todo:WAIT or tag:shop)", "Door", "Plumber"),
            asked("\"ratio:two\"", ratio),
            asked("\"must stay\"", "Greenhouse"),
            asked("nowhere")));
  }

  static List<Refused> refused() {
    return List.of(
        new Refused("seeds nope:x", "unknown filter (character 7)"),
        new Refused("tag:", "a value is missing (character 1)"),
        new Refused("tag:shop and", "a condition is missing (character 13)"));
  }
}
