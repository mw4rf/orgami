package orgami.app.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.CalendarOutcome;
import orgami.engine.query.QueryError;
import orgami.store.ExportFile;

class CalendarTextsTest {
  private static final Path FILE = Path.of("/somewhere/orgami.ics").toAbsolutePath();

  @ParameterizedTest
  @EnumSource
  void everyFailureSaysWhyAndWhatToDo(Language language) {
    CalendarTexts texts = new CalendarTexts(Messages.load(language));
    List<CalendarOutcome> failures = new ArrayList<>();
    for (CalendarOutcome.Reason reason : CalendarOutcome.Reason.values()) {
      failures.add(new CalendarOutcome.NotStarted(reason));
    }
    for (ExportFile.Reason reason : ExportFile.Reason.values()) {
      failures.add(new CalendarOutcome.Refused(FILE, reason));
    }
    for (QueryError.Kind kind : QueryError.Kind.values()) {
      failures.add(new CalendarOutcome.InvalidQuery(new QueryError(kind, 0, 1)));
    }
    failures.add(new CalendarOutcome.Failed(FILE, true));
    failures.add(new CalendarOutcome.Failed(FILE, false));

    Set<String> words = new HashSet<>();
    for (CalendarOutcome failure : failures) {
      assertTrue(words.add(texts.outcome(failure)), failure.toString());
      assertFalse(texts.help(failure).isBlank(), failure.toString());
      if (failure instanceof CalendarOutcome.Refused || failure instanceof CalendarOutcome.Failed) {
        assertTrue(texts.help(failure).contains(FILE.toString()), failure.toString());
      }
    }
  }

  @Test
  void aSuccessNamesTheFileAndWhatIsLeftOut() {
    CalendarTexts texts = new CalendarTexts(Messages.load(Language.ENGLISH));
    assertEquals(
        "Calendar exported: 1 event in orgami.ics",
        texts.outcome(new CalendarOutcome.Exported(FILE, 1, 0)));
    assertEquals(
        "Calendar exported: 3 events in orgami.ics (2 dates computed by Emacs left out)",
        texts.outcome(new CalendarOutcome.Exported(FILE, 3, 2)));
  }
}
