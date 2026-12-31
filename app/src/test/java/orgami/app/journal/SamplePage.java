package orgami.app.journal;

import java.time.LocalDate;
import java.util.List;
import orgami.app.i18n.Messages;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;

/** Made-up texts and the pages of them. */
final class SamplePage {
  static final LocalDate TODAY = LocalDate.of(2027, 1, 12);
  static final Messages MESSAGES = Messages.load(Messages.Language.ENGLISH);

  /** One entry with every construct. */
  static final String GARDEN =
      """
      #+TITLE: Garden
      Before any heading.
      - [ ] Buy seeds
      * Spring
      ** TODO [#A] Visit of the orchard [1/3] :outside:trees:
      SCHEDULED: <2027-01-13 Wed 10:30-12:00> DEADLINE: <2027-01-15 Fri>
      :PROPERTIES:
      :CUSTOM_ID: hidden-value
      :END:
      The light comes through the *old* branches at /dawn/.
      Keep the _north_ side free, ~prune --dry~ and +never+ in frost.

      /See also/ [[Plan of the beds]]
      :NOTES:
      hidden drawer
      :END:
      # hidden comment
      #+CAPTION: hidden caption
      *** To check
      - [X] Access to the yard
      - [ ] Height of the trellis
      - [-] Width of the gate, see [[https://example.org/gates][the guide]]
        1. [X] With the post
        2. [ ] Without it, [[file:gate.org]]

           After a while.
      - Spade :: for the /edges/
      *** TODO Tools :shed:
      DEADLINE: <2027-01-11 Mon>
      | Tool | Count |
      |------+-------|
      | Rake | 2 |
      | *Hoe* | 13 |

      #+begin_src sh
        ls beds
          wc -l
      #+end_src
      : as it is
      **** Deeper
      Text of the deepest.
      -----
      Not an #+end_thing, \\alpha and {{{macro}}} <2027-02-01 Mon>
      *** Empty
      ** Next
      Not on the page.
      """;

  private SamplePage() {}

  static Preferences preferences() {
    return Preferences.DEFAULTS;
  }

  static FileOutline file(String text) {
    return SampleAgenda.outline(preferences(), text);
  }

  static EntryInfo entry(FileOutline file, String title) {
    return file.entries().stream()
        .filter(entry -> entry.title().startsWith(title))
        .findFirst()
        .orElseThrow();
  }

  static PageContent of(String text, String title) {
    FileOutline file = file(text);
    return PageContent.of(file, entry(file, title), preferences(), MESSAGES, TODAY);
  }

  static PageContent whole(String text) {
    return PageContent.of(file(text), "Garden", preferences(), MESSAGES, TODAY);
  }

  static PageContent garden() {
    return of(GARDEN, "Visit of the orchard");
  }

  static List<String> words(PageContent page) {
    return page.rows().stream().map(row -> PageRuns.plain(row.runs())).toList();
  }
}
