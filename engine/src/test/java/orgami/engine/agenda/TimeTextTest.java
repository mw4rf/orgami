package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import orgami.orgcore.text.OrgCharacters;

class TimeTextTest {
  /** The class of the pattern must follow the definition of {@code org-core}. */
  @Test
  void theCharactersOfAWordAreThoseOfOrg() {
    Pattern word = Pattern.compile(TimeText.WORD);
    for (int point = 0; point <= Character.MAX_CODE_POINT; point++) {
      if (point < Character.MIN_SURROGATE || point > Character.MAX_SURROGATE) {
        assertEquals(
            OrgCharacters.isWord(point),
            word.matcher(Character.toString(point)).matches(),
            Integer.toHexString(point));
      }
    }
  }
}
