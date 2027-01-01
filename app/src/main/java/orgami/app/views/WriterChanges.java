package orgami.app.views;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import orgami.app.calendar.CalendarChanges;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.SessionState;
import orgami.app.write.Change;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.store.FileSnapshot;
import orgami.store.Preview;
import orgami.store.WriteResult;

/**
 * Gives a calendar the writer of the session, and its words for what was not written. The listener
 * of the writer is told too, so that the banner of any other change appears beside the notice of
 * the calendar. Used on the JavaFX Application Thread.
 */
public final class WriterChanges implements CalendarChanges {
  private final Writer writer;
  private final Supplier<SessionState> state;
  private final Messages messages;
  private final WriteBanners banners;

  /**
   * @param state gives the state that the calendar shows, or a later one
   */
  public WriterChanges(Writer writer, Supplier<SessionState> state, Messages messages) {
    this.writer = writer;
    this.state = state;
    this.messages = messages;
    this.banners = new WriteBanners(messages, Path::toString, writer::submitOverriding);
  }

  @Override
  public Optional<String> obstacle(SelectedEntry entry) {
    return obstacle(entry.path());
  }

  /** Returns why a file cannot be written, in words for the user. */
  public Optional<String> obstacle(Path file) {
    return obstacle(file, state.get(), messages);
  }

  /** Does the same in some state, on any thread. */
  public static Optional<String> obstacle(Path file, SessionState now, Messages messages) {
    if (now.hasInvalidPreferences()) {
      return Optional.of(messages.text("write.blocked.invalid-preferences"));
    }
    return Optional.ofNullable(now.content().files().get(file))
        .map(FileSnapshot::readOnlyReasons)
        .filter(reasons -> !reasons.isEmpty())
        .map(reasons ->
            reasons.stream()
                .map(reason -> ReadOnlyTexts.text(reason, messages))
                .collect(Collectors.joining(" ")));
  }

  @Override
  public void submit(Change change, Consumer<Result> done) {
    writer.submit(change, outcome -> done.accept(result(outcome)));
  }

  private Result result(Outcome outcome) {
    return switch (outcome) {
      case Outcome.Finished finished when finished.result() instanceof WriteResult.Written _ ->
          new Result.Written();
      case Outcome.Finished finished when finished.result() instanceof WriteResult.NoChange _ ->
          new Result.Nothing();
      case Outcome.GivenUp _ -> new Result.Nothing();
      // The entry goes back to its place, and the window shows what the change would do.
      case Outcome.Rehearsed(_, _, Preview.Change _) -> new Result.Nothing();
      case Outcome.Rehearsed(_, _, Preview.NoChange _) -> new Result.Nothing();
      default -> new Result.Refused(banners.of(outcome).map(Banner::text).orElseThrow());
    };
  }
}
