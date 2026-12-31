package orgami.app.journal;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.PreferencePath;

/**
 * The note of the day in the middle of a {@link JournalPage} (plan/UI.md §3): the head above it,
 * the note itself, which is a pale page to write on as long as there is none, and the row that adds
 * an entry under it. Used on the JavaFX Application Thread.
 */
public final class JournalNote {
  /** The setting that turns the notes of days on. */
  private static final PreferencePath MODE = PreferencePath.of("notes", "daily", "mode");

  /** What the note asks of the window. */
  public interface Owner {
    /** Runs something once the text that is written may be left; else nothing happens. */
    void leave(Runnable then);

    /**
     * Makes the page that the note of a day would be, off the JavaFX Application Thread; nothing if
     * there is one meanwhile.
     */
    Optional<PageContent> draft(LocalDate day, SessionState state);

    /**
     * Adds an entry to the note of a day, which is created first if there is none.
     *
     * @param done gets whether it is in the file; else the user knows why
     */
    void add(LocalDate day, String text, Consumer<Boolean> done);

    /** Asks for the entry again that could not be added. */
    void askAgain(LocalDate day, String text);

    void openInWiki(PageSubject note);

    /** Shows the note as it is in its file, to be edited. */
    void showSource(PageSubject note);

    /** Moves the open tasks of earlier notes to the note that is shown, that of today. */
    void carryOver();

    /** Leads to a setting. */
    void showSetting(PreferencePath key);
  }

  /** What a draft is of: another pattern of the notes makes another one. */
  private record Draft(LocalDate day) {}

  private final Messages messages;
  private final PagePane pane;
  private final Owner owner;
  private final NoteHead head;
  private final TextField field = new TextField();
  private final StackPane row = new StackPane();

  /** Null until {@link #setDayProperties}. */
  private NoteProperties properties;

  private LocalDate day;
  private SessionState state;

  public JournalNote(Messages messages, JournalPage page, Commands commands, Owner owner) {
    this.messages = messages;
    this.owner = owner;
    pane = page.pane();
    pane.setMarksTasks(true);
    head = new NoteHead(messages, commands, owner);
    field.getStyleClass().add("journal-add");
    field.setPromptText(messages.text("journal.add.prompt"));
    field.setOnAction(_ -> add());
    field.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            pane.focusText();
          }
        });
    StackPane inner = new StackPane(field);
    inner.getStyleClass().add("journal-add-row");
    row.getChildren().add(inner);
    row.setVisible(false);
    pane.setAfter(row);
    page.setJournalNote(this);
    page.dayProperty()
        .subscribe(shown ->
            head.setDates(
                shown.stream()
                    .flatMap(one -> one.journal().dates().stream())
                    .map(DayName::text)
                    .collect(Collectors.joining(" · "))));
  }

  /** What is above the note. */
  Node head() {
    return head;
  }

  /** Gives the head the margins of the text under it. */
  void alignHead(double side) {
    head.align(side);
  }

  /**
   * Sets what a click on the week, the month or the year of the day does, in place of opening the
   * note of that period.
   */
  public void setOnPeriod(BiConsumer<NotePeriod, LocalDate> action) {
    head.setOnPeriod(action);
  }

  /** The lines of the menu of the note, to which others can be added. */
  public ObservableList<MenuItem> menuItems() {
    return head.menuItems();
  }

  /** Puts something under the dates of the day, such as its properties; null for nothing. */
  public void setProperties(Node node) {
    head.setProperties(node);
  }

  /** Puts the properties of the day there, which then follow what is shown. */
  public void setDayProperties(NoteProperties line) {
    properties = line;
    setProperties(line);
  }

  /** Whether what was asked for the head is there. */
  boolean isReady() {
    return properties == null || properties.isReady();
  }

  boolean hasFailed() {
    return properties != null && properties.hasFailed();
  }

  // --- What is shown ---------------------------------------------------------

  /** Shows the note of a day, or what is in its place. */
  void show(LocalDate wanted, JournalPage.Note note, SessionState now) {
    follow(wanted, note, now);
    switch (note) {
      case JournalPage.Note.There(PageSubject subject) -> pane.show(subject, now);
      case JournalPage.Note.Missing() ->
          pane.showDraft(new Draft(wanted), () -> owner.draft(wanted, now), now);
      case JournalPage.Note.Refused(String reason) -> say(reason, "");
      case JournalPage.Note.None() -> {
        Button open = new Button(messages.text("journal.off.open"));
        open.getStyleClass().add("primary-button");
        open.setAccessibleHelp(messages.text("journal.off.help"));
        open.setOnAction(_ -> owner.showSetting(MODE));
        say(messages.text("journal.off"), messages.text("journal.no-line"), open);
      }
    }
  }

  /**
   * Shows the note of a day while it is written.
   *
   * @param editor what it is written in
   */
  void show(LocalDate wanted, JournalPage.Note note, SessionState now, Node editor) {
    follow(wanted, note, now);
    if (note instanceof JournalPage.Note.There(PageSubject subject)) {
      pane.showEditor(subject, editor, now);
    } else {
      pane.showEditor(editor, now);
    }
  }

  /** The page of an entry is in the place of the note. */
  void hide() {
    row.setVisible(false);
  }

  private void follow(LocalDate wanted, JournalPage.Note note, SessionState now) {
    if (!wanted.equals(day)) {
      // What was typed for a day is not added to another one.
      field.clear();
    }
    day = wanted;
    state = now;
    head.show(wanted, note, now);
    if (properties != null) {
      properties.show(wanted, !(note instanceof JournalPage.Note.None), now);
    }
    row.setVisible(
        note instanceof JournalPage.Note.There || note instanceof JournalPage.Note.Missing);
    String name = new DateWords(messages, now.today()).full(wanted);
    field.setAccessibleText(messages.text("journal.add.name", name));
  }

  /** The words that are there already stay, with the focus of their button. */
  private void say(String title, String text, Node... actions) {
    String key = title + "\n" + text;
    if (pane.instead().filter(node -> key.equals(node.getUserData())).isPresent()) {
      return;
    }
    MessagePane message = new MessagePane(title, text, actions);
    message.setUserData(key);
    pane.showInstead(message);
  }

  // --- Add an entry ----------------------------------------------------------

  /** Gives the keyboard to the row that adds an entry; false if it is not there. */
  public boolean startEntry() {
    boolean there = row.isVisible() && pane.isVisible();
    if (there) {
      field.requestFocus();
    }
    return there;
  }

  private void add() {
    String text = field.getText().strip();
    if (text.isEmpty()) {
      return;
    }
    LocalDate of = day;
    owner.leave(() -> {
      // The next one can be typed at once.
      field.clear();
      owner.add(of, text, added -> added(of, text, added));
    });
  }

  private void added(LocalDate of, String text, boolean added) {
    boolean here = of.equals(day) && row.isVisible();
    if (added) {
      if (here) {
        pane.showEnd();
      }
    } else if (here && field.getText().isEmpty()) {
      field.setText(text);
      field.end();
    } else if (!state.preferences().safety().dryRun()) {
      owner.askAgain(of, text);
    }
  }
}
