package orgami.app.history;

import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.controls.SheetPane;
import orgami.app.i18n.Messages;
import orgami.engine.git.Questions;
import orgami.engine.git.Questions.Question;

/**
 * Asks the questions of ssh in a sheet of the window, while git waits on a thread of its own. There
 * is no answer while the window is not shown, nor once it is closed.
 */
public final class GitQuestions implements Questions.Asker {
  private final SheetPane sheets;
  private final ObservableBooleanValue shown;
  private final Messages messages;
  private final Runnable before;

  /**
   * @param shown whether the window is
   * @param before makes room for the sheet, which would wait behind another one
   */
  public GitQuestions(
      SheetPane sheets, ObservableBooleanValue shown, Messages messages, Runnable before) {
    this.sheets = sheets;
    this.shown = shown;
    this.messages = messages;
    this.before = before;
  }

  /** One question that is shown. Used on the JavaFX Application Thread, but for its end. */
  private final class Asked {
    private final CompletableFuture<Optional<char[]>> end = new CompletableFuture<>();
    private final ChangeListener<Boolean> withWindow =
        (_, _, visible) -> {
          if (!visible) {
            finish(Optional.empty());
          }
        };
    private GitQuestionSheet sheet;

    void open(Question question) {
      if (end.isDone() || !shown.get()) {
        end.complete(Optional.empty());
        return;
      }
      before.run();
      sheet = new GitQuestionSheet(messages, question, this::finish);
      shown.addListener(withWindow);
      sheets.open(sheet);
    }

    void finish(Optional<char[]> answer) {
      if (sheet != null) {
        shown.removeListener(withWindow);
        sheets.close(sheet);
        sheet = null;
      }
      if (!end.complete(answer)) {
        answer.ifPresent(characters -> Arrays.fill(characters, '\0'));
      }
    }
  }

  @Override
  public Optional<char[]> ask(Question question) throws InterruptedException {
    Asked asked = new Asked();
    Platform.runLater(() -> asked.open(question));
    try {
      return asked.end.get();
    } catch (InterruptedException e) {
      asked.end.complete(Optional.empty());
      Platform.runLater(() -> asked.finish(Optional.empty()));
      throw e;
    } catch (ExecutionException e) {
      throw new IllegalStateException(e);
    }
  }
}
