package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.TextClipboard;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.engine.history.EntryPairs;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.Version;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.IdHolder;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.RestoreEntry;
import orgami.engine.settings.OrgFile;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.FileSnapshot;
import orgami.store.Refusal;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * What brings something back from the version of a note that is shown: the whole version, an entry
 * of it, or a passage that it does not have any more. Used on the JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>A version and an entry are written by the writer of the application, each as one operation
 *       for the state of the file that it was compared with. A passage is typed in the text of
 *       today, and written when that is saved. There is no other way.
 *   <li>Nothing that is typed and not saved is lost without a question.
 *   <li>Whatever is not done says why, and the version is still in sight then.
 * </ul>
 */
public final class RestoreGestures {
  /** What the window does for it. */
  public interface Host {
    /** What keeps the application from writing now, a dry run apart. */
    Optional<Outcome.Obstacle> obstacle();

    /**
     * Runs something once nothing is typed in the text of today that the file does not have: it is
     * saved, or the user gives it up. If the user does not, nothing runs. The note may be shown as
     * it is now by then.
     */
    void settle(Runnable then);

    /** Opens a sheet, which closes with its answer. */
    <T> void open(Consumer<T> answer, Function<Consumer<T>, Node> maker);

    void restore(Path file, WriteRequest request, Consumer<Outcome> done);

    /** Shows what a save of another text would do, in a dry run. */
    void rehearse(Passage passage, String text);

    void tell(Outcome outcome);

    void tell(Banner banner);

    /** What the window calls a note. */
    String name(Path file);
  }

  /** The place in the bar: before what only looks. */
  private static final int IN_BAR = 1;

  private final PastView past;
  private final ChangeMarks marks;
  private final OrgEditor today;
  private final Messages messages;
  private final WriteBanners words;
  private final Background background;
  private final Clock clock;
  private final Host host;
  private final Background.Slot placing;

  private final ReadOnlyObjectWrapper<Optional<String>> versionObstacle = obstacle("version");
  private final ReadOnlyObjectWrapper<Optional<String>> entryObstacle = obstacle("entry");
  private final ReadOnlyObjectWrapper<Optional<String>> passageObstacle = obstacle("passage");

  /** The entries of the version shown, while its text is. */
  private Optional<FileOutline> outline = Optional.empty();

  private Optional<RestoreSheet> sheet = Optional.empty();

  /**
   * @param today the editor whose place the past takes
   */
  public RestoreGestures(
      PastView past,
      ChangeMarks marks,
      OrgEditor today,
      Messages messages,
      WriteBanners words,
      Background background,
      Clock clock,
      Host host) {
    this.past = past;
    this.marks = marks;
    this.today = today;
    this.messages = messages;
    this.words = words;
    this.background = background;
    this.clock = clock;
    this.host = host;
    this.placing = background.slot();
    String name = messages.text(CommandId.RESTORE_VERSION.messageKey());
    Button button =
        past.addAction(
            IN_BAR,
            messages.text("restore.bar"),
            this::restoreVersion,
            Bindings.createBooleanBinding(() -> versionObstacle.get().isEmpty(), versionObstacle));
    button.setAccessibleHelp(name);
    button.setTooltip(new Tooltip(name));
    button.managedProperty().bind(past.pastProperty());
    past.textProperty()
        .addListener((_, _, _) -> {
          outline = past.reader().passage().map(open -> FileOutline.of(open.file()));
          update();
        });
    past.pastProperty().addListener((_, _, _) -> update());
    past.againstProperty().addListener((_, _, _) -> update());
    marks.setOnPastMarks(this::update);
    past.reader().control().selectionProperty().addListener((_, _, _) -> update());
    past.reader().control().setMenuItems(this::menuItems);
    update();
  }

  private ReadOnlyObjectWrapper<Optional<String>> obstacle(String name) {
    return new ReadOnlyObjectWrapper<>(this, name, Optional.of(""));
  }

  // --- What can be done --------------------------------------------------------

  /** Why the version cannot be restored, for the user; empty if it can be asked for. */
  public ReadOnlyObjectProperty<Optional<String>> versionObstacleProperty() {
    return versionObstacle.getReadOnlyProperty();
  }

  /** The same for the entry of the caret in the version. */
  public ReadOnlyObjectProperty<Optional<String>> entryObstacleProperty() {
    return entryObstacle.getReadOnlyProperty();
  }

  /** The same for the removed passages at the caret in the version. */
  public ReadOnlyObjectProperty<Optional<String>> passageObstacleProperty() {
    return passageObstacle.getReadOnlyProperty();
  }

  private void update() {
    boolean isPast = past.pastProperty().get();
    boolean isText = past.textProperty().get().isPresent();
    Optional<String> none =
        !isPast
            ? Optional.of(messages.text("palette.reason.no-version"))
            : !isText
                ? Optional.of(messages.text("palette.reason.no-version-text"))
                : Optional.empty();
    versionObstacle.set(none);
    entryObstacle.set(
        none.or(() ->
            entryAt(past.reader().caretInFile()).isPresent()
                ? Optional.empty()
                : Optional.of(messages.text("palette.reason.no-version-entry"))));
    passageObstacle.set(
        none.or(() ->
            isComparedWithNow()
                ? Optional.of(messages.text("palette.reason.passage-in-now"))
                : marks.removedAt(Optional.empty()).isEmpty()
                    ? Optional.of(messages.text("palette.reason.no-removed-passage"))
                    : Optional.empty()));
  }

  /** What such a version does not have is in the note of today: there is nothing to take back. */
  private boolean isComparedWithNow() {
    return past.againstProperty().get() instanceof Against.Now;
  }

  private OptionalInt entryAt(int offset) {
    List<EntryInfo> entries = outline.map(FileOutline::entries).orElse(List.of());
    int found = -1;
    for (int i = 0; i < entries.size() && entries.get(i).entry().span().start() <= offset; i++) {
      found = i;
    }
    return found < 0 ? OptionalInt.empty() : OptionalInt.of(found);
  }

  /** The entry whose heading is on a line of the version. */
  private OptionalInt headingAt(int line) {
    EditorControl control = past.reader().control();
    int start = control.document().offsetOf(new TextPoint(line, 0));
    int inFile = past.reader().passage().map(open -> open.offsetInFile(start)).orElse(start);
    OptionalInt entry = entryAt(inFile);
    // A byte order mark is before the first heading, and in no line that is shown.
    return entry.isPresent()
            && control.document().line(line).startsWith("*")
            && inFile - outline.orElseThrow().entries().get(entry.getAsInt()).entry().span().start()
                <= 1
        ? entry
        : OptionalInt.empty();
  }

  private List<MenuItem> menuItems(Optional<Point2D> point) {
    if (versionObstacle.get().isPresent()) {
      return List.of();
    }
    EditorControl control = past.reader().control();
    List<MenuItem> items = new ArrayList<>();
    List<NoteChanges.Removed> removed =
        isComparedWithNow() ? List.of() : marks.removedAt(point.map(control::localToScene));
    if (!removed.isEmpty()) {
      items.add(item(CommandId.TAKE_BACK_PASSAGE, () -> takeBack(removed)));
    }
    // A passage stands between the lines: what is under the pointer is then no heading.
    if (point.isEmpty() || removed.isEmpty()) {
      int line =
          point
              .map(at -> control.textAt(at.getX(), at.getY()))
              .orElseGet(() -> control.selection().caret())
              .line();
      headingAt(line)
          .ifPresent(entry -> items.add(item(CommandId.RESTORE_ENTRY, () -> restoreEntry(entry))));
    }
    return items;
  }

  private MenuItem item(CommandId command, Runnable action) {
    MenuItem item = new MenuItem(messages.text(command.messageKey()));
    item.setId(command.action());
    item.setOnAction(_ -> action.run());
    return item;
  }

  /** Has the sheet that is open follow the files. */
  public void follow() {
    sheet.ifPresent(RestoreSheet::follow);
  }

  // --- For all -----------------------------------------------------------------

  /** Whether something is in the way of a write; it is told. */
  private boolean isBlocked(Path file) {
    Optional<Outcome.Obstacle> obstacle = host.obstacle();
    obstacle.ifPresent(why -> host.tell(new Outcome.Blocked(file, why)));
    return obstacle.isPresent();
  }

  private void refuse(Path file, String operation, String why, List<Banner.Action> actions) {
    host.tell(words.refused(file, why, Concern.ofFile(operation)).offering(actions));
  }

  private void inform(Path file, String title, String text) {
    host.tell(
        new Banner(
            Banner.Tone.INFORMATION,
            Banner.Subject.of(Banner.Subject.Kind.NOTE, file),
            title,
            text,
            List.of()));
  }

  private Optional<OrgFile> now(Path file) {
    return past.host().state().content().outline(file).map(FileOutline::file);
  }

  /**
   * Has nothing left that is typed and not saved, then does something for the version that is
   * shown. If the note had to be shown as it is now for that, the version is shown again.
   */
  private void settle(Path file, Version version, Runnable then) {
    Against against = past.againstProperty().get();
    int caret = past.reader().caretInFile();
    host.settle(() -> {
      if (!past.pastProperty().get()) {
        past.open(file, version.id(), new Sight.Range(new Span(caret, caret)), against);
      }
      then.run();
    });
  }

  // --- The whole version -------------------------------------------------------

  /** Asks whether the note is to be again as in the version shown, and writes it then. */
  public void restoreVersion() {
    Optional<Version> shown = past.shownProperty().get();
    Optional<SourceText> text = past.textProperty().get();
    Path file = past.noteProperty().get().orElse(null);
    if (file == null || shown.isEmpty() || text.isEmpty() || isBlocked(file)) {
      return;
    }
    settle(file, shown.get(), () -> ask(file, shown.get(), text.get()));
  }

  private void ask(Path file, Version version, SourceText text) {
    SessionState state = past.host().state();
    host.<Optional<Outcome>>open(
        answer -> {
          sheet = Optional.empty();
          answer.ifPresent(outcome -> {
            if (outcome instanceof Outcome.Finished) {
              showNow(file);
            }
            host.tell(outcome);
          });
        },
        close -> {
          RestoreSheet made =
              new RestoreSheet(
                  file,
                  host.name(file),
                  version,
                  text,
                  new VersionWords(messages, state.today(), clock.getZone()),
                  messages,
                  words,
                  background,
                  past.host()::state,
                  (request, done) -> host.restore(file, request, done),
                  close);
          sheet = Optional.of(made);
          return made;
        });
  }

  /** The note as it is now, all of it. */
  private void showNow(Path file) {
    past.backToNow();
    if (!hasWhole(file)) {
      past.host().edit(file, () -> {});
    }
  }

  private boolean hasWhole(Path file) {
    return today
        .passage()
        .filter(open -> open.path().equals(file) && open.extent() == Extent.WHOLE_FILE)
        .isPresent();
  }

  // --- An entry ------------------------------------------------------------------

  /** Brings back the entry of the caret in the version shown. */
  public void restoreEntry() {
    entryAt(past.reader().caretInFile()).ifPresent(this::restoreEntry);
  }

  private void restoreEntry(int entry) {
    Optional<Version> shown = past.shownProperty().get();
    Path file = past.noteProperty().get().orElse(null);
    if (file == null || shown.isEmpty() || outline.isEmpty() || isBlocked(file)) {
      return;
    }
    Document version = outline.get().file().document();
    settle(file, shown.get(), () -> restore(file, version, entry));
  }

  private void restore(Path file, Document version, int entry) {
    Optional<OrgFile> now = now(file);
    if (now.isEmpty()) {
      refuse(file, "restore-entry", messages.text("restore.gone"), List.of());
      return;
    }
    Document compared = now.get().document();
    RestoreEntry operation = new RestoreEntry(version, entry, compared);
    // The operation knows one file only.
    Optional<Path> other = holder(operation.identifiers(), file);
    if (other.isPresent()) {
      refuse(
          file,
          operation.name(),
          messages.text("restore.entry.identifier-elsewhere", host.name(other.get())),
          List.of());
      return;
    }
    EntryPairs pairs = EntryPairs.between(version, compared);
    boolean without =
        pairs.laterOf(entry).isEmpty() && pairs.laterOf(pairs.earlierParent(entry)).isEmpty();
    SessionState state = past.host().state();
    WriteRequest request =
        new OperationRequests(state.preferences(), clock).onFile(operation, file);
    host.restore(file, request, outcome -> restored(file, version, entry, without, outcome));
  }

  private void restored(Path file, Document version, int entry, boolean without, Outcome outcome) {
    if (hasKey(outcome, orgami.engine.operations.Refusal.ID_ALREADY_USED.key())) {
      refuse(file, "restore-entry", messages.text("restore.entry.identifier-here"), List.of());
      return;
    }
    host.tell(outcome);
    if (outcome instanceof Outcome.Finished finished) {
      if (finished.result() instanceof WriteResult.NoChange) {
        inform(file, messages.text("restore.entry.same"), messages.text("restore.entry.same.text"));
      } else if (!outcome.isRefusal()) {
        if (without) {
          inform(
              file,
              messages.text("restore.entry.at-end"),
              messages.text("restore.entry.at-end.text"));
        }
        showNow(file);
        goTo(file, version, entry);
      }
    }
  }

  private static boolean hasKey(Outcome outcome, String key) {
    return outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Refused(List<Refusal> reasons)
        && reasons.contains(new Refusal.ByOperation(key));
  }

  /** Has an entry in sight in the note as it is now. */
  private void goTo(Path file, Document version, int entry) {
    Optional<OrgFile> now = now(file);
    if (now.isEmpty() || !hasWhole(file) || today.isModified()) {
      return;
    }
    Document document = now.get().document();
    OptionalInt found = EntryPairs.between(version, document).laterOf(entry);
    found.ifPresent(at -> {
      int start = document.allEntries().get(at).span().start();
      int inText = today.passage().orElseThrow().offsetOf(start);
      today.select(new Span(inText, inText));
    });
  }

  /** The first other note that has one of some identifiers. */
  private Optional<Path> holder(Iterable<String> identifiers, Path file) {
    for (String id : identifiers) {
      Optional<Path> found =
          past.host().state().content().index().withId(id).stream()
              .map(IdHolder::file)
              .filter(other -> !other.equals(file))
              .findFirst();
      if (found.isPresent()) {
        return found;
      }
    }
    return Optional.empty();
  }

  // --- A passage ---------------------------------------------------------------

  /** Takes back into the text of today what the version has removed at the caret. */
  public void takeBack() {
    List<NoteChanges.Removed> removed = marks.removedAt(Optional.empty());
    if (!removed.isEmpty() && !isComparedWithNow()) {
      takeBack(removed);
    }
  }

  private void takeBack(List<NoteChanges.Removed> passages) {
    Path file = past.noteProperty().get().orElse(null);
    Comparison shown =
        past.comparisonProperty()
            .get()
            .filter(one -> marks.changes().filter(one.changes()::equals).isPresent())
            .orElse(null);
    if (file != null && shown != null) {
      takeBack(file, shown, passages);
    }
  }

  private void takeBack(Path file, Comparison shown, List<NoteChanges.Removed> passages) {
    if (isBlocked(file)) {
      return;
    }
    String text = PassagePlace.text(shown, passages);
    Optional<FileSnapshot> snapshot =
        Optional.ofNullable(past.host().state().content().files().get(file));
    if (now(file).isEmpty() || snapshot.isEmpty()) {
      refusePassage(file, text, messages.text("restore.gone"));
      return;
    }
    if (!snapshot.get().readOnlyReasons().isEmpty()) {
      refusePassage(
          file,
          text,
          words.text(new Refusal.ReadOnlyFile(snapshot.get().readOnlyReasons().getFirst())));
      return;
    }
    if (!hasWhole(file)) {
      // Its place may be in another part of the note than the one that is open.
      past.host().edit(file, () -> takeBack(file, shown, passages));
      return;
    }
    Passage open = today.passage().orElseThrow();
    String typed = today.text();
    SessionState state = past.host().state();
    placing.submit(
        () -> {
          OrgFile now = open.with(typed, state.preferences());
          boolean crlf =
              open.file().document().source().lineEndings().style() == LineEndings.Style.CRLF;
          return new Placed(
              PassagePlace.of(shown, passages, now, crlf ? "\r\n" : "\n"),
              PassagePlace.identifiers(typed));
        },
        placed -> {
          if (!today.text().equals(typed) || !today.passage().equals(Optional.of(open))) {
            // Saved or changed since: the place is looked for again.
            takeBack(file, shown, passages);
          } else {
            type(file, open, typed, text, placed);
          }
        },
        _ -> refusePassage(file, text, messages.text("restore.passage.failed")));
  }

  /**
   * @param identifiers those of the text of today
   */
  private record Placed(PassagePlace.Result place, List<String> identifiers) {}

  private void type(Path file, Passage open, String typed, String text, Placed placed) {
    if (isBlocked(file)) {
      return;
    }
    switch (placed.place()) {
      case PassagePlace.Result.None(PassagePlace.Reason reason) ->
          refusePassage(
              file,
              text,
              messages.text("restore.passage." + reason.name().toLowerCase(Locale.ROOT)));
      case PassagePlace.Result.Edits(List<TextEdit> edits, Span back) -> {
        List<String> brought = PassagePlace.identifiers(text);
        Optional<Path> holder =
            brought.stream().anyMatch(placed.identifiers()::contains)
                ? Optional.of(file)
                : holder(brought, file);
        if (holder.isPresent()) {
          refusePassage(
              file, text, messages.text("restore.passage.identifier", host.name(holder.get())));
          return;
        }
        int start = open.startWith(typed);
        List<TextEdit> inText =
            edits.stream()
                .map(edit ->
                    new TextEdit(edit.start() - start, edit.end() - start, edit.replacement()))
                .toList();
        if (past.host().state().preferences().safety().dryRun()) {
          StringBuilder result = new StringBuilder(typed);
          for (TextEdit edit : inText.reversed()) {
            result.replace(edit.start(), edit.end(), edit.replacement());
          }
          host.rehearse(open, result.toString());
          return;
        }
        past.backToNow();
        if (!today.type(inText)) {
          refusePassage(file, text, messages.text("restore.passage.failed"));
          return;
        }
        int at = back.start() - start;
        today.select(new Span(at, at));
        today.requestFocus();
      }
    }
  }

  private void refusePassage(Path file, String text, String why) {
    refuse(
        file,
        "restore-passage",
        why,
        List.of(
            new Banner.Action(
                messages.text("restore.passage.copy"), () -> TextClipboard.put(text))));
  }
}
