package orgami.orgcore.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.StructureDigest.Property;

class DocumentOutlineTest {
  @Test
  void hasWhatTheDigestHasAndMore() {
    EntryOutline entry =
        outline(
                """
                * TODO [#A] Title :x:
                :PROPERTIES:
                :ID: 1
                :END:
                :LOGBOOK:
                - note
                :END:
                #+CATEGORY: c
                #+begin_quote
                #+begin_src java
                #+end_src
                #+end_quote
                """)
            .entries()
            .getFirst();

    assertEquals(Optional.of("TODO"), entry.keyword());
    assertEquals(Optional.of("[#A]"), entry.priority());
    assertEquals("Title", entry.title());
    assertEquals(List.of("x"), entry.tags());
    assertEquals(
        new BodyOutline(
            List.of(new Property("ID", "1")),
            List.of("LOGBOOK"),
            List.of("quote", "src"),
            List.of(new Property("CATEGORY", "c")),
            List.of()),
        entry.body());
  }

  /** Lines are separated by a bar. */
  @ParameterizedTest
  @CsvSource(
      value = {
        "text ; ''",
        ":END: ; :END:",
        "\uFEFF:END: ; :END:",
        ":LOG:|text ; :LOG:",
        "  :LOG: ; :LOG:",
        ":LOG: \t|text ; :LOG:",
        "a|#+BEGIN_SRC java ; #+BEGIN_SRC java",
        "#+end_src ; #+end_src",
        ":a b: ; ''",
        ":: ; ''",
        ":a: ; :a:",
        "text: ; ''",
        ":text ; ''",
        "- :LOG: ; ''",
        "- a|  :LOG: ; :LOG:",
        "#+begin_src|#+begin_src x|#+end_src ; #+begin_src x",
        "#+begin_src|#+begin_srcs|:END:|#+end_src ; ''",
        "#+begin_quote|#+begin_quote|#+end_quote ; #+begin_quote"
      },
      delimiter = ';')
  void findsDelimitersWithoutTheirOtherHalf(String text, String expected) {
    assertEquals(
        expected, String.join("|", outline(text.replace('|', '\n')).zerothSection().unbalanced()));
  }

  private static DocumentOutline outline(String text) {
    return DocumentOutline.of(OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS));
  }
}
