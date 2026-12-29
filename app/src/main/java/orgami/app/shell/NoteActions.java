package orgami.app.shell;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.note.DiscardSheet;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.write.Outcome;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.WriteResult;

/**
 * The note editor in the window: what it has open, what is saved, and what must happen before it is
 * left. Used on the JavaFX Application Thread.
 */
final class NoteActions {
  private final MainWindow window;
  private final Writer writer;
  private final Messages messages;
  private final EntryActions actions;
  private final OrgEditor editor;
  private SessionState state;

  /** Whether a save is on its way. */
  private boolean saving;

  /**
   * @param close shows again what was shown before the editor
   */
  NoteActions(
      MainWindow window,
      Writer writer,
      Messages messages,
      EntryActions actions,
      SessionState state,
      Runnable close) {
    this.window = window;
    this.writer = writer;
    this.messages = messages;
    this.actions = actions;
    this.state = state;
    this.editor = new OrgEditor(messages);
    editor.setOnSave(this::save);
    editor.setOnClose(close);
    editor.setOnEdit(this::showSteps);
    editor.focusedProperty().addListener((_, _, _) -> showSteps());
    window
        .commands()
        .on(
            CommandId.SAVE,
            this::save,
            editor.modifiedProperty().and(window.sheets().openProperty().not()),
            messages.text("palette.reason.nothing-to-save"));
  }

  private void showSteps() {
    actions.setTextInUse(editor.focusedProperty().get() ? Optional.of(editor) : Optional.empty());
  }

  Node node() {
    return editor.node();
  }

  OrgEditor editor() {
    return editor;
  }

  boolean isOpen() {
    return editor.passage().isPresent();
  }

  /** The entry whose text is open; nothing if it is the text of a file. */
  Optional<EntryInfo> entry() {
    return editor.passage().flatMap(Passage::entry);
  }

  /** The file that the text is of. */
  Optional<Path> file() {
    return editor.passage().map(Passage::path);
  }

  /** Whether something is typed that the file does not have. */
  boolean isUnsaved() {
    return editor.isModified();
  }

  /** Opens a passage in place of the one that is open, which must have been left. */
  void open(Passage passage) {
    editor.open(passage, state);
  }

  // --- The files -------------------------------------------------------------

  /** Follows the files. */
  void follow(SessionState now) {
    state = now;
    editor.follow(now);
    if (saving || editor.passage().isEmpty()) {
      return;
    }
    Passage open = editor.passage().get();
    now.content()
        .outline(open.path())
        .flatMap(open::in)
        .ifPresent(found -> {
          if (found.text().equals(open.text())) {
            editor.rebase(found);
          } else if (!editor.isModified()) {
            editor.take(found);
          }
          editor.follow(now);
        });
  }

  // --- Saving ----------------------------------------------------------------

  void save() {
    save(_ -> {});
  }

  /**
   * @param done receives whether the file has the text now
   */
  private void save(Consumer<Boolean> done) {
    if (saving || !editor.isModified() || !editor.isWritable()) {
      done.accept(!editor.isModified());
      return;
    }
    Passage passage = editor.passage().orElseThrow();
    String text = editor.text();
    saving = true;
    writer.save(
        passage.path(),
        requests -> passage.request(requests, text),
        outcome -> {
          saving = false;
          actions.tell(outcome);
          if (outcome instanceof Outcome.Finished finished
              && finished.result() instanceof WriteResult.Written written) {
            saved(passage, text, written.snapshot());
          }
          follow(state);
          done.accept(!editor.isModified());
        });
  }

  /** Takes the text as it is in the file now, which may have got a final newline. */
  private void saved(Passage passage, String text, FileSnapshot written) {
    if (!(written.content() instanceof OrgText org)) {
      return;
    }
    OrgFile file =
        new OrgFile(
            written.path(),
            org.document(),
            new SettingsReader(state.preferences()).settings(org.document()));
    passage
        .inWritten(FileOutline.of(file))
        .ifPresent(now -> {
          if (editor.text().equals(text)) {
            editor.take(now);
          } else {
            editor.rebase(now);
          }
        });
  }

  // --- Leaving ---------------------------------------------------------------

  /**
   * Runs something that takes the place of the editor. If the text is not in the file, the user
   * says first whether it is lost; it stays open otherwise.
   */
  void leave(Runnable then) {
    if (!editor.isModified()) {
      editor.forget();
      then.run();
      return;
    }
    actions.<Boolean>open(
        discard -> {
          if (discard) {
            editor.forget();
            then.run();
          } else {
            editor.requestFocus();
          }
        },
        answer ->
            new DiscardSheet(
                messages, editor.title(), messages.text("note-editor.leave.unsaved"), answer));
  }
}
