package orgami.app.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Outcome;
import orgami.engine.history.ChangedEntry;
import orgami.engine.history.EntryPairs;
import orgami.engine.history.Version;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.store.FileSnapshot;
import orgami.store.Fingerprint;
import orgami.store.VersionRequests;
import orgami.store.WriteRequest;

/**
 * Asks whether a note is to be again what it was in a version, and says in counts what that changes
 * in the note as it is now. It stays open, with the reason, when the restoration is refused. Enter
 * and Escape give up. Used on the JavaFX Application Thread.
 *
 * <p>Invariant: what is asked for is always a request for the state of the file that the counts are
 * of. If the file changes, they are made again, and nothing can be restored meanwhile.
 */
public final class RestoreSheet extends VBox {
  /** What is counted from the note as it is now to the version. */
  record Counts(int added, int removed, int changed, int linesAdded, int linesRemoved) {
    /** Compares two texts of a note. Not for the JavaFX thread. */
    static Counts between(OrgFile now, OrgFile version) {
      int added = 0;
      int removed = 0;
      int changed = 0;
      for (ChangedEntry entry : Comparison.between(now, version).changes().entries()) {
        switch (entry) {
          case ChangedEntry.Added _ -> added++;
          case ChangedEntry.Removed _ -> removed++;
          case ChangedEntry.Changed one -> changed += one.later() == EntryPairs.TOP ? 0 : 1;
        }
      }
      int linesAdded = 0;
      int linesRemoved = 0;
      for (LineDiff.Line line :
          LineDiff.between(now.document().source(), version.document().source()).lines()) {
        switch (line.kind()) {
          case ADDED -> linesAdded++;
          case REMOVED -> linesRemoved++;
          default -> {}
        }
      }
      return new Counts(added, removed, changed, linesAdded, linesRemoved);
    }

    boolean isNothing() {
      return linesAdded == 0 && linesRemoved == 0;
    }
  }

  private final Path file;
  private final Function<Path, String> name;
  private final SourceText version;
  private final Messages messages;
  private final WriteBanners words;
  private final Supplier<SessionState> state;
  private final BiConsumer<WriteRequest, Consumer<Outcome>> writes;
  private final Consumer<Optional<Outcome>> close;
  private final Background.Slot comparing;

  private final VBox counts = new VBox();
  private final Label reason;
  private final Button restore = new Button();
  private final Button anyway = new Button();
  private final Button cancel = new Button();

  /** What the counts are of, or will be; empty before, and if there is no such file. */
  private Optional<Fingerprint> compared = Optional.empty();

  private Optional<WriteRequest> request = Optional.empty();
  private boolean restoring;

  /** Whether what is told is why the last restoration was refused. */
  private boolean refused;

  /**
   * @param name gives what the window calls a note
   * @param shown the version, whose text {@code version} is
   * @param state the session as it is whenever it is asked
   * @param writes gives a request to the writer, and what became of it back
   * @param close called once: receives what became of the restoration, or nothing if the user gives
   *     it up
   */
  RestoreSheet(
      Path file,
      Function<Path, String> name,
      Version shown,
      SourceText version,
      VersionWords when,
      Messages messages,
      WriteBanners words,
      Background background,
      Supplier<SessionState> state,
      BiConsumer<WriteRequest, Consumer<Outcome>> writes,
      Consumer<Optional<Outcome>> close) {
    this.file = file;
    this.name = name;
    this.version = version;
    this.messages = messages;
    this.words = words;
    this.state = state;
    this.writes = writes;
    this.close = close;
    this.comparing = background.slot();
    getStyleClass().addAll("sheet", "restore-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    String title = messages.text("restore.sheet.title");
    String about =
        messages.text(
            "restore.sheet.about", name.apply(file), when.date(shown), when.origin(shown));
    counts.getStyleClass().add("restore-counts");
    reason = label("", "refusal-text");
    restore.setText(messages.text("restore.sheet.restore"));
    restore.setAccessibleHelp(title + " " + about);
    restore.setOnAction(_ -> request.ifPresent(this::restore));
    anyway.setText(messages.text("backups.anyway"));
    anyway.setOnAction(_ -> request.map(WriteRequest::overridingPolicy).ifPresent(this::restore));
    cancel.setText(messages.text("restore.sheet.cancel"));
    cancel.getStyleClass().add("primary-button");
    cancel.setAccessibleHelp(title + " " + about);
    cancel.setOnAction(_ -> giveUp());
    FlowPane actions = new FlowPane(restore, anyway, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(title, "sheet-title"),
            label(about, "sheet-question"),
            counts,
            label(messages.text("restore.sheet.undo"), "sheet-text"),
            reason,
            actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            giveUp();
          } else if (event.getCode() == KeyCode.ENTER) {
            event.consume();
            if (!event.isShortcutDown()) {
              (restore.isFocused() ? restore : anyway.isFocused() ? anyway : cancel).fire();
            }
          }
        });
    tell("");
    show(anyway, false);
    compare();
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  @Override
  public void requestFocus() {
    cancel.requestFocus();
  }

  /** While a restoration is on its way, its outcome is not known: the sheet waits for it. */
  private void giveUp() {
    if (!restoring) {
      close(Optional.empty());
    }
  }

  private void close(Optional<Outcome> outcome) {
    comparing.cancel();
    close.accept(outcome);
  }

  private Optional<FileSnapshot> snapshot() {
    return Optional.ofNullable(state.get().content().files().get(file));
  }

  /** Follows the files: if the note is another one, the counts are those of that one. */
  void follow() {
    if (!restoring && !snapshot().flatMap(one -> one.content().fingerprint()).equals(compared)) {
      if (!refused) {
        // Else the refusal says it, and that nothing was written.
        tell(messages.text("restore.sheet.changed"));
      }
      compare();
    }
  }

  private void compare() {
    allow(Optional.empty());
    SessionState now = state.get();
    compared = snapshot().flatMap(one -> one.content().fingerprint());
    Optional<OrgFile> today = now.content().outline(file).map(outline -> outline.file());
    if (compared.isEmpty() || today.isEmpty()) {
      comparing.cancel();
      counts.getChildren().clear();
      tell(messages.text("restore.gone"));
      return;
    }
    if (version.length() > 0 && !version.text().endsWith("\n")) {
      counts.getChildren().clear();
      tell(messages.text("restore.no-newline"));
      return;
    }
    say(List.of(messages.text("restore.sheet.comparing")));
    Fingerprint of = compared.get();
    SettingsReader settings = new SettingsReader(now.preferences());
    VersionLoader.submit(
        comparing,
        () -> Counts.between(today.get(), settings.read(file, version)),
        found -> {
          say(lines(found));
          if (!found.isNothing()) {
            allow(Optional.of(VersionRequests.wholeFile(file, Utf8.encode(version.text()), of)));
          }
        },
        () -> {
          counts.getChildren().clear();
          tell(messages.text("restore.sheet.failed"));
        });
  }

  private List<String> lines(Counts found) {
    if (found.isNothing()) {
      return List.of(messages.text("restore.sheet.same"));
    }
    List<String> lines = new ArrayList<>();
    count(lines, "restore.sheet.added", found.added());
    count(lines, "restore.sheet.removed", found.removed());
    count(lines, "restore.sheet.changed-entries", found.changed());
    lines.add(
        messages.text(
            "restore.sheet.lines",
            messages.whole(found.linesAdded()),
            messages.whole(found.linesRemoved())));
    // Not refused: the entry that has it there may be the copy.
    PassagePlace.holder(state.get(), PassagePlace.identifiers(version.text()), file)
        .ifPresent(
            other -> lines.add(messages.text("restore.identifier-elsewhere", name.apply(other))));
    return lines;
  }

  private void count(List<String> lines, String key, int number) {
    if (number > 0) {
      lines.add(messages.count(key, number));
    }
  }

  private void say(List<String> lines) {
    counts.getChildren().setAll(lines.stream().map(line -> label(line, "sheet-text")).toList());
  }

  private void restore(WriteRequest wanted) {
    if (restoring) {
      return;
    }
    restoring = true;
    refused = false;
    allow(Optional.empty());
    show(anyway, false);
    tell("");
    writes.accept(wanted, this::restored);
  }

  private void restored(Outcome outcome) {
    restoring = false;
    if (!outcome.isRefusal()) {
      close(Optional.of(outcome));
      return;
    }
    // The file may not be what was compared: it is compared again, and the reason stays.
    String why = words.reason(outcome);
    compare();
    refused = true;
    tell(why);
    show(anyway, outcome instanceof Outcome.Finished finished && finished.overriding().isPresent());
    cancel.requestFocus();
  }

  private void allow(Optional<WriteRequest> value) {
    request = value;
    restore.setDisable(value.isEmpty());
    anyway.setDisable(value.isEmpty());
  }

  private void tell(String why) {
    reason.setText(why);
    show(reason, !why.isEmpty());
  }

  private static void show(Node node, boolean shown) {
    node.setVisible(shown);
    node.setManaged(shown);
  }
}
