package orgami.engine.toml;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValueTextTest {
  /** The bar stands for the end that is expected. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "1|",
        "-1.5| # c",
        "true|\n",
        "true|\r\n",
        "1|, 2]",
        "1|}",
        "\"\"| x",
        "\"a # ] \\\" b\"| # c",
        "\"a\\\\\"| # c",
        "'a\\'| 'b'",
        "\"\"\"\na\" \"\" b\"\"\"\"\"| x",
        "a| x",
        "[]| x",
        "[ 1, [ ']' ], # ]\n { a = \"}\" } ]| ]",
        "{ a = [1], b = '}' }| }",
      })
  void valueEndsWhereTheSyntaxSays(String marked) {
    int end = marked.indexOf('|');

    assertEquals(end, ValueText.end(marked.replace("|", ""), 0));
  }
}
