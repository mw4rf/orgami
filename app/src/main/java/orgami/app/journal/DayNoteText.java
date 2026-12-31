package orgami.app.journal;

import java.time.LocalDate;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;

/** Shows the note of a day in a pane, or why there is none, with the offer to create it. */
final class DayNoteText {
  private final Messages messages;
  private final PagePane pane;
  private final Consumer<LocalDate> create;

  /**
   * @param create makes the note of a day
   */
  DayNoteText(Messages messages, PagePane pane, Consumer<LocalDate> create) {
    this.messages = messages;
    this.pane = pane;
    this.create = create;
  }

  /**
   * @param missing what is said under the offer to create the note; may be empty
   * @param none what is said if the preferences want no notes for days
   */
  void show(LocalDate day, JournalPage.Note note, SessionState state, String missing, String none) {
    switch (note) {
      case JournalPage.Note.There(PageSubject subject) -> pane.show(subject, state);
      case JournalPage.Note.Missing() -> {
        Button button = new Button(messages.text("journal.note.create"));
        button.getStyleClass().add("primary-button");
        String name = new DateWords(messages, state.today()).full(day);
        button.setAccessibleHelp(messages.text("notes.day.create.of", name));
        button.setOnAction(_ -> create.accept(day));
        offer(day, messages.text("notes.day.none"), missing, button);
      }
      case JournalPage.Note.Refused(String reason) -> offer(day, reason, "");
      case JournalPage.Note.None() -> offer(day, none, "");
    }
  }

  /** The words that are there already stay, with the focus of their button. */
  private void offer(LocalDate day, String title, String text, Node... actions) {
    String key = day + "\n" + title + "\n" + messages.dates().format();
    if (pane.instead().filter(node -> key.equals(node.getUserData())).isPresent()) {
      return;
    }
    MessagePane message = new MessagePane(title, text, actions);
    message.setUserData(key);
    pane.showInstead(message);
  }
}
