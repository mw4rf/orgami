package orgami.app.editor.org;

import java.util.function.Function;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.tree.Document;

/** A synthetic text that has everything the editor styles, and Org's default settings. */
public final class OrgSample {
  public static final Function<Document, Settings> SETTINGS =
      new SettingsReader(Preferences.DEFAULTS)::settings;

  public static final String TEXT =
      """
      #+TITLE: Garden notebook
      #+TODO: TODO WAIT | DONE DROPPED
      # A comment line

      * TODO [#A] Plant the *early* beans [1/2]                        :garden:spring:
      SCHEDULED: <2027-03-02 Tue 09:00> DEADLINE: <2027-03-20 Sat>
      :PROPERTIES:
      :Effort: 0:45
      :END:
      Read [[https://example.org/beans][the page on /beans/]], https://example.org or [[Tools]].
      Emphasis: *bold*, /italic/, _underlined_, +struck+, =verbatim= and ~code~, \\alpha.
      Seen [2027-02-11 Thu], a note[fn:1], a <<target>> and {{{version}}}.
      - [ ] seeds
      - [X] string
        1. [@3] numbered
      - depth :: two fingers
      ** WAIT Ask for a second spade
      :LOGBOOK:
      CLOCK: [2027-02-01 Mon 10:00]--[2027-02-01 Mon 10:30] =>  0:30
      :END:
      *** DROPPED Rent one
      **** COMMENT Level four
      ***** Level five
      * DONE Compare prices
      | Shop  | Price |
      |-------+-------|
      | North |    12 |
      #+TBLFM: @3$2=12
      -----
      #+begin_src python :results none
      # how many rows
      def rows(length, step=0.4):
          return "%d rows" % (length / step)
      #+end_src
      #+begin_quote
      A quoted *line*.
      #+end_quote
      #+begin_example
      ,* no headline
      #+end_example
      : fixed width
      [fn:1] The text of the note.
      """;

  private OrgSample() {}
}
