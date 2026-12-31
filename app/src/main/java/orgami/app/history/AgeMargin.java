package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.editor.LineAges;
import orgami.app.editor.LineAges.Age;
import orgami.app.i18n.Messages;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.LineAge;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.history.TextAge;
import orgami.engine.history.Version;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.settings.OrgFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Has the editor show how old the lines of a note are. Git is asked in the background when a note
 * is opened, after it is saved, and when there may be another commit: never because of a key. What
 * is typed meanwhile is not committed, which the editor knows by itself. Used on the JavaFX
 * Application Thread.
 */
public final class AgeMargin {
  private static final Log LOG = Log.of(AgeMargin.class);

  /** What the window does for it. */
  public interface Host {
    /** The state of the session as the editor follows it. */
    SessionState state();

    /** What the versions are read with; empty while no folder is open. */
    Optional<HistoryAccess> access();
  }

  /** What an answer is for. */
  private record Asked(Passage passage, LocalDate today, DatePreferences dates) {}

  /** The answer for a text. */
  private record Known(Passage passage, String text, LineAges ages) {}

  /**
   * What git says.
   *
   * @param none why there is no repository; empty if there is one
   * @param ages empty if they were not asked for
   */
  private record Answer(Optional<Repository.Reason> none, Optional<LineAges> ages) {}

  private final OrgEditor editor;
  private final PastView past;
  private final ReadOnlyBooleanProperty shown;
  private final Background.Slot slot;
  private final Messages messages;
  private final Clock clock;
  private final Host host;
  private final ReadOnlyObjectWrapper<Optional<String>> obstacle =
      new ReadOnlyObjectWrapper<>(this, "obstacle", Optional.empty());

  /** What was asked for last; null if the next look asks again. */
  private Asked asked;

  /** The folder whose repository is known; null if none is. */
  private Path folder;

  private Optional<Repository.Reason> none = Optional.empty();

  /** What git is asked with, while it is. */
  private Optional<NoteRepository> reading = Optional.empty();

  private Optional<Known> known = Optional.empty();

  /**
   * @param shown whether the user wants the ages
   */
  public AgeMargin(
      OrgEditor editor,
      PastView past,
      ReadOnlyBooleanProperty shown,
      Background background,
      Messages messages,
      Clock clock,
      Host host) {
    this.editor = editor;
    this.past = past;
    this.shown = shown;
    this.slot = background.slot();
    this.messages = messages;
    this.clock = clock;
    this.host = host;
    shown.addListener((_, _, _) -> {
      asked = null;
      follow();
    });
    past.pastProperty().addListener((_, _, _) -> tell());
    editor
        .modifiedProperty()
        .addListener((_, _, modified) -> {
          if (!modified) {
            showKnown();
          }
        });
    tell();
  }

  /** Why the ages cannot be shown, in words; empty if they can. */
  public ReadOnlyObjectProperty<Optional<String>> obstacleProperty() {
    return obstacle.getReadOnlyProperty();
  }

  /** Whether git is being asked. */
  boolean isReading() {
    return reading.isPresent();
  }

  /** Follows the note that is open and the files. Asks git only if something may be another. */
  public void follow() {
    Optional<Passage> passage = editor.passage();
    if (passage.isEmpty()) {
      forget();
      return;
    }
    SessionState state = host.state();
    Asked now = new Asked(passage.get(), state.today(), state.preferences().dates());
    boolean sameFolder = passage.get().path().getParent().equals(folder);
    if (!now.equals(asked) && (shown.get() || !sameFolder || asked == null)) {
      asked = now;
      ask(passage.get());
    }
    tell();
  }

  /** Asks again, as there may be another commit, or a repository. */
  public void lookAgain() {
    asked = null;
    follow();
  }

  /** Ends what is asked; there is no note any more. */
  public void forget() {
    stop();
    asked = null;
    folder = null;
    none = Optional.empty();
    known = Optional.empty();
    editor.control().clearAges();
    tell();
  }

  private void stop() {
    slot.cancel();
    reading.ifPresent(NoteRepository::close);
    reading = Optional.empty();
  }

  private void ask(Passage passage) {
    stop();
    Optional<HistoryAccess> access = host.access();
    if (access.isEmpty()) {
      return;
    }
    boolean wanted = shown.get();
    if (wanted) {
      editor.control().awaitAges();
    } else {
      known = Optional.empty();
      editor.control().clearAges();
    }
    SessionState state = host.state();
    String text = editor.text();
    AgeWords words = new AgeWords(messages, state.today(), clock.getZone());
    NoteRepository repository = new NoteRepository();
    reading = Optional.of(repository);
    slot.submit(
        () -> {
          try (repository) {
            return switch (repository.open(passage.path(), access.get())) {
              case NoteRepository.None(Repository.Reason reason) ->
                  new Answer(Optional.of(reason), Optional.empty());
              case NoteRepository.Found found ->
                  new Answer(
                      Optional.empty(),
                      wanted
                          ? Optional.of(read(repository, found, passage, text, state, words))
                          : Optional.empty());
            };
          }
        },
        answer -> {
          reading = Optional.empty();
          folder = passage.path().getParent();
          none = answer.none();
          known = answer.ages().map(ages -> new Known(passage, text, ages));
          answer.ages().ifPresentOrElse(editor.control()::setAges, editor.control()::clearAges);
          tell();
        },
        failure -> {
          // What was there stays: the lines that have changed say so.
          reading = Optional.empty();
          if (failure instanceof GitException git) {
            LOG.warning("The age of a note could not be read: {0}", LogValue.code(git.kind()));
          } else {
            // The message of another exception may hold a path or a text of a file.
            LOG.error("The age of a note could not be read: {0}", LogValue.type(failure));
          }
        });
  }

  private static LineAges read(
      NoteRepository reading,
      NoteRepository.Found found,
      Passage passage,
      String text,
      SessionState state,
      AgeWords words)
      throws GitException {
    OrgFile today = passage.with(text, state.preferences());
    String all = today.document().source().text();
    int first = breaks(all.substring(0, passage.startWith(text)));
    // What is after the last line break is a line of the editor, but no line of the file.
    int count = breaks(text) + (text.isEmpty() || text.endsWith("\n") ? 0 : 1);
    List<Optional<LineAge>> lines = new ArrayList<>();
    for (TextAge.Stretch stretch :
        TextAge.of(found.repository(), today.path(), today.document().source()).stretches()) {
      for (int line = stretch.line(); line < stretch.line() + stretch.count(); line++) {
        if (line >= first && line < first + count) {
          lines.add(stretch.age());
        }
      }
    }
    reading.requireOpen();
    Map<LineAge, Age> ages = new HashMap<>();
    Map<String, Version.Origin> origins = origins(found, today.path(), lines);
    lines.stream()
        .flatMap(Optional::stream)
        .distinct()
        .forEach(
            age -> ages.put(age, words.age(age, Optional.ofNullable(origins.get(age.commit())))));
    Age none = words.none();
    return new LineAges(lines.stream().map(age -> age.map(ages::get).orElse(none)).toList(), none);
  }

  private static int breaks(String text) {
    return (int) text.chars().filter(c -> c == '\n').count();
  }

  /** Who made the commits: git tells it with the versions of the file, not with the lines. */
  private static Map<String, Version.Origin> origins(
      NoteRepository.Found found, Path file, List<Optional<LineAge>> lines) throws GitException {
    Set<String> missing = new HashSet<>();
    lines.forEach(line -> line.ifPresent(age -> missing.add(age.commit())));
    Map<String, Version.Origin> origins = new HashMap<>();
    if (missing.isEmpty()) {
      return origins;
    }
    try (Listing<FileVersion> versions = found.repository().versions(file)) {
      for (Optional<FileVersion> next = versions.next();
          next.isPresent() && !missing.isEmpty();
          next = versions.next()) {
        String commit = next.get().commit().id();
        if (missing.remove(commit)) {
          origins.put(commit, found.origin(next.get().commit().author()));
        }
      }
    }
    return origins;
  }

  /** What was typed is undone: the lines are those that git was asked for. */
  private void showKnown() {
    if (reading.isEmpty()
        && known
            .filter(answer ->
                editor.passage().equals(Optional.of(answer.passage()))
                    && editor.text().equals(answer.text()))
            .isPresent()) {
      editor.control().awaitAges();
      editor.control().setAges(known.get().ages());
    }
  }

  private void tell() {
    String why =
        editor.passage().isEmpty()
            ? "palette.reason.no-text"
            : past.pastProperty().get()
                ? "palette.reason.age-past"
                : none.map(reason ->
                        switch (reason) {
                          case NO_GIT -> "palette.reason.age-no-git";
                          case UNREADABLE_ANSWER -> "palette.reason.age-unreadable";
                          case NOT_A_REPOSITORY, BARE -> "palette.reason.age-no-repository";
                        })
                    .orElse("");
    obstacle.set(why.isEmpty() ? Optional.empty() : Optional.of(messages.text(why)));
  }
}
