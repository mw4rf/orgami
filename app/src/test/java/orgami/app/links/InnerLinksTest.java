package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InnerLinksTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[Walk]]",
        "x [[https://a.org]] [[*Walk]]",
        "[[file:a.org]]",
        "<id:one>",
        "id:one",
        "ID:one",
        "file:a.org",
        "file+emacs:a.org",
        "<file+sys:a.org>"
      })
  void aLinkToAPlaceIsSeen(String text) {
    assertTrue(InnerLinks.mayHaveOne(text));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        ":",
        "* A\n:PROPERTIES:\n:ID: one\n:CUSTOM_ID: two\n:END:\n#+title: x\n",
        "https://a.org [[https://a.org][x]] [[http://a.org]]",
        "at 10:30, file: none",
      })
  void aFileWithoutOneCostsNoIndex(String text) {
    assertFalse(InnerLinks.mayHaveOne(text));
  }
}
