package orgami.app.shell;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import orgami.app.editor.org.LinkText;
import orgami.app.history.ChangedDay;
import orgami.app.history.ChangedThatDay;
import orgami.app.history.Sight;
import orgami.app.history.VersionSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.note.LinkCommands;
import orgami.app.note.Passage;
import orgami.app.session.HistoryAccess;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.Span;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * What was changed on the day that the Journal shows: tells its part when there may be another
 * commit, and opens the versions that its lines are of. It writes nothing.
 */
final class DayChangeActions {
  private static final Log LOG = Log.of(DayChangeActions.class);

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final LinkActions links;
  private final NoteActions notes;
  private final Supplier<SessionState> state;
  private final Background background;
  private final Background.Slot reading;
  private final ChangedThatDay part;

  DayChangeActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      LinkActions links,
      NoteActions notes,
      Supplier<SessionState> state) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.links = links;
    this.notes = notes;
    this.state = state;
    this.background = background;
    this.reading = background.slot();
    this.part =
        new ChangedThatDay(background, messages, session::history, session.clock(), this::open);
    // A run of git may have made a commit, or received some.
    session
        .syncProperty()
        .addListener((_, before, after) -> {
          if (before.running().isPresent() && after.running().isEmpty()) {
            part.lookAgain();
          }
        });
    // Another program may have made one meanwhile: that changes no file, so nothing says it.
    window
        .stage()
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (focused) {
            part.lookAgain();
          }
        });
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            part.showNothing();
          }
        });
  }

  /** The part to be put under the note of the day. */
  ChangedThatDay part() {
    return part;
  }

  /** Opens a note in its past; one that is not there any more has its text in a sheet. */
  private void open(LocalDate day, ChangedDay.Line line) {
    ChangedDay.Target target = line.target();
    if (!target.deleted() && state.get().content().outline(target.file()).isPresent()) {
      notes.past().open(target.file(), target.version(), target.sight(), target.against());
    } else {
      openAlone(day, line);
    }
  }

  private void openAlone(LocalDate day, ChangedDay.Line line) {
    Optional<HistoryAccess> access = session.history();
    if (access.isEmpty()) {
      return;
    }
    SessionState now = state.get();
    String date = new DateWords(messages, now.today()).full(day);
    VersionSheet[] sheet = new VersionSheet[1];
    Runnable close =
        () -> {
          reading.cancel();
          window.sheets().close(sheet[0]);
        };
    sheet[0] =
        new VersionSheet(
            line.name(),
            messages.text(
                line.target().deleted() ? "changed-day.sheet.deleted" : "changed-day.sheet.gone",
                date),
            messages,
            linksFrom(close),
            close);
    sheet[0].reader().setImages(background, session.home());
    window.sheets().open(sheet[0]);
    reading.submit(
        () -> read(line.target(), access.get(), now),
        found -> show(found, line.target(), now, sheet[0]),
        failure -> {
          // The message of an exception may hold a path or a text of a file.
          LOG.warning("A version could not be read: {0}", LogValue.type(failure));
          sheet[0].showNothing(messages.text("changed-day.sheet.unreadable"));
        });
  }

  /** What a version has, and its outline if that is a text. */
  private record Version(TextContent content, Optional<Passage> passage) {
    @Override
    public String toString() {
      return "Version[]";
    }
  }

  private static Version read(ChangedDay.Target target, HistoryAccess access, SessionState now)
      throws GitException {
    if (!(Repository.find(access.git(), target.repository())
        instanceof Repository.Search.Found(Repository repository))) {
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
    try (repository) {
      TextContent content = repository.text(target.version().id(), target.version().path());
      return new Version(
          content,
          content instanceof TextContent.Found(var text)
              ? Optional.of(
                  Passage.wholeFile(
                      FileOutline.of(
                          new SettingsReader(now.preferences()).read(target.file(), text))))
              : Optional.empty());
    }
  }

  private void show(Version found, ChangedDay.Target target, SessionState now, VersionSheet sheet) {
    Optional<Span> sight =
        target.sight() instanceof Sight.Range(Span span) ? Optional.of(span) : Optional.empty();
    found
        .passage()
        .ifPresentOrElse(
            passage -> sheet.show(passage, now, sight),
            () ->
                sheet.showNothing(
                    messages.text(
                        switch (found.content()) {
                          case TextContent.NotText _ -> "history.not-text";
                          case TextContent.TooLarge _ -> "history.too-large";
                          case TextContent.Absent _, TextContent.Found _ -> "history.absent";
                        })));
  }

  /** What a link leads to is behind the sheet, which is closed first. */
  private LinkCommands linksFrom(Runnable close) {
    LinkCommands following = links.onlyFollowing();
    return new LinkCommands() {
      @Override
      public void follow(Passage passage, String typed, LinkText link, Consumer<String> tell) {
        close.run();
        following.follow(passage, typed, link, tell);
      }

      @Override
      public void ask(
          Passage passage, BooleanSupplier unsaved, String selected, LinkCommands.Place place) {
        following.ask(passage, unsaved, selected, place);
      }

      @Override
      public void goTo(LocalDate day) {
        close.run();
        following.goTo(day);
      }
    };
  }
}
