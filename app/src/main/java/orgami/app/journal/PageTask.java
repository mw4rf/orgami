package orgami.app.journal;

import java.util.List;
import java.util.stream.Stream;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.Box;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.journal.PageRow.Heading;
import orgami.app.model.ListItem.KeywordMark;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.tree.CheckboxState;

/** Something to do on a page: a box, or an entry below that of the page with a state. Immutable. */
sealed interface PageTask {
  String text();

  CheckboxState state();

  record OfBox(String text, CheckboxState state, BoxPlace box) implements PageTask {
    @Override
    public String toString() {
      return "OfBox[" + state + "]";
    }
  }

  record OfEntry(String text, CheckboxState state, EntryInfo entry) implements PageTask {
    @Override
    public String toString() {
      return "OfEntry[" + state + "]";
    }
  }

  /** Returns those of a page, in the order of its text. */
  static List<PageTask> of(PageContent page) {
    return page.rows().stream()
        .<PageTask>flatMap(row ->
            switch (row) {
              case Body body when body.box().isPresent() -> {
                Box box = body.box().get();
                yield Stream.of(new OfBox(text(body), box.state(), box.place()));
              }
              case Heading heading
                  when heading.facts().keyword().isPresent() && heading.entry().isPresent() -> {
                KeywordMark keyword = heading.facts().keyword().get();
                yield Stream.of(
                    new OfEntry(
                        text(heading),
                        keyword.done() ? CheckboxState.CHECKED : CheckboxState.EMPTY,
                        heading.entry().get()));
              }
              default -> Stream.empty();
            })
        .toList();
  }

  private static String text(PageRow row) {
    return PageRuns.plain(row.runs()).strip();
  }
}
