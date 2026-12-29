package orgami.app.editor.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The code of source blocks: a few languages, and never a failure. */
class CodeTokeniserTest {
  private static List<String> read(String language, String... lines) {
    CodeTokeniser tokeniser = CodeTokeniser.of(language).orElseThrow();
    List<String> found = new ArrayList<>();
    int state = CodeTokeniser.START;
    for (String line : lines) {
      state =
          tokeniser.read(
              line,
              0,
              line.length(),
              state,
              (start, end, name) -> found.add(line.substring(start, end) + "=" + name));
    }
    return found.stream().map(part -> part.replace("code-", "")).toList();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '~',
      quoteCharacter = '`',
      value = {
        "python~ def f(): return 'a\\'b' # c~ def=keyword,return=keyword,'a\\'b'=string,# c=comment",
        "emacs-lisp~ (let* ((x-if 12)) \"a\") ; b~ let*=keyword,12=number,\"a\"=string,; b=comment",
        "sh~ if [ $# -gt 1 ] # c~ if=keyword,1=number,# c=comment",
        "Bash~ echo 'a\\' fi~ 'a\\'=string,fi=keyword",
        "java~ var a1 = 0x1F + 'c'~ var=keyword,0x1F=number,'c'=string",
        "json~ {\"a\": true}~ \"a\"=string,true=keyword",
        "C~ return \"/* a\" /* b */~ return=keyword,\"/* a\"=string,/* b */=comment",
        "SQL~ SELECT a -- b~ SELECT=keyword,-- b=comment"
      })
  void readsALine(String language, String line, String expected) {
    assertEquals(List.of(expected.split(",")), read(language, line));
  }

  @Test
  void goesOnFromLineToLine() {
    assertEquals(
        List.of("/* a=comment", "b=comment", "*/=comment", "int=keyword"),
        read("java", "/* a", "b", "*/ int"));
    assertEquals(
        List.of("\"\"\"a=string", "\"\"\"=string", "if=keyword"),
        read("python", "\"\"\"a", "\"\"\" if"));
    assertEquals(
        List.of("\"a=string", "if=keyword"), read("java", "\"a", "if"), "a string of one line");
    assertEquals(List.of("'a=string", "b'=string"), read("shell", "'a", "b'"));
  }

  @Test
  void anUnknownLanguageHasNone() {
    assertTrue(CodeTokeniser.of("klingon").isEmpty());
    assertTrue(CodeTokeniser.of("").isEmpty());
  }

  /** Any line, whatever the state: ranges in order, inside the line. */
  @Test
  void neverFails() {
    Random random = new Random(20261229L);
    String characters = "ab1 \"'`\\/*#-;$_\t\u00e9\ud83d\ude00";
    for (String language : CodeGrammar.BY_NAME.keySet()) {
      int state = CodeTokeniser.START;
      for (int i = 0; i < 2_000; i++) {
        StringBuilder line = new StringBuilder("xx");
        int length = random.nextInt(12);
        for (int j = 0; j < length; j++) {
          line.append(characters.charAt(random.nextInt(characters.length())));
        }
        int[] at = {2};
        state =
            CodeTokeniser.of(language)
                .orElseThrow()
                .read(
                    line.toString(),
                    2,
                    line.length(),
                    state,
                    (start, end, name) -> {
                      assertTrue(start >= at[0] && end >= start && end <= line.length());
                      at[0] = end;
                    });
      }
    }
  }
}
