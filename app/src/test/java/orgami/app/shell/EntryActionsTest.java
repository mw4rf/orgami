package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.engine.operations.Outcome.Question;

class EntryActionsTest {
  @ParameterizedTest
  @EnumSource
  void everyQuestionOfAnOperationHasItsWords(Language language) {
    Messages messages = Messages.load(language);
    for (Question question : Question.values()) {
      assertTrue(messages.find(EntryActions.key(question)).isPresent(), question.name());
      assertFalse(messages.text(EntryActions.key(question)).isBlank());
    }
  }
}
