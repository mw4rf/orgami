package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.links.Mentioned;
import orgami.app.model.Banner;
import orgami.app.model.FileNames;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.CaptureForm;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.PairOutcome;
import orgami.app.write.Part;
import orgami.app.write.PartsOutcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.LinkWriter;
import orgami.engine.links.LinkWriter.Written;
import orgami.engine.links.Mention;
import orgami.engine.links.MentionLink;
import orgami.engine.operations.InTurn;
import orgami.engine.operations.Operation;
import orgami.engine.preferences.Preferences;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.WriteRequest;

/**
 * Makes a mention of an entry or of a file a link to it. The identifier that the link needs is
 * written with it, as one step to undo. Used on the JavaFX Application Thread.
 */
final class MentionActions {
  private static final Log LOG = Log.of(MentionActions.class);

  private final MainWindow window;
  private final Session session;
  private final Background background;
  private final Messages messages;
  private final EntryActions actions;
  private final LinkActions links;
  private final NoteActions notes;

  MentionActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      LinkActions links,
      NoteActions notes) {
    this.window = window;
    this.session = session;
    this.background = background;
    this.messages = messages;
    this.actions = actions;
    this.links = links;
    this.notes = notes;
  }

  /** What is written for a link, or why nothing is. */
  private sealed interface Made {
    /**
     * @param operation the name of the change that has the link
     * @param target the file that gets an identifier, if one does
     */
    record Change(Part part, String operation, Optional<Path> target) implements Made {}

    /**
     * @param key what is said
     */
    record Not(String key) implements Made {}
  }

  /** Writes the link in the place of the words. */
  void link(Mentioned.Target target, Mentioned.Row row) {
    if (!actions.available().get() || !row.canBeLinked()) {
      return;
    }
    Writer writer = session.writer();
    writer.alone(release -> {
      SessionState now = session.stateProperty().get();
      WorkspaceContent content = now.content();
      // The files may have changed since the list was made.
      Optional<EntryInfo> entry =
          target
              .entry()
              .flatMap(one -> CaptureForm.follow(new SelectedEntry(one), content))
              .map(SelectedEntry::info);
      if (content.outline(target.file()).isEmpty()
          || entry.isPresent() != target.entry().isPresent()) {
        refuse(row, messages.text("editor.link.gone"));
        release.run();
        return;
      }
      Mentioned.Target followed = new Mentioned.Target(target.file(), entry);
      links
          .workspace()
          .ask(
              background.slot(),
              content,
              resolver -> made(resolver, now.preferences(), content, followed, row.mention()),
              made -> {
                switch (made) {
                  case Made.Not(String key) -> {
                    refuse(row, messages.text(key));
                    release.run();
                  }
                  case Made.Change change -> submit(row, change, release);
                }
              },
              failure -> {
                // The message of an exception may hold a text of a file.
                LOG.error("A mention could not be made a link: {0}", LogValue.type(failure));
                refuse(row, messages.text("editor.link.failed"));
                release.run();
              });
    });
  }

  private Made made(
      LinkResolver resolver,
      Preferences preferences,
      WorkspaceContent content,
      Mentioned.Target target,
      Mention mention) {
    Path from = mention.file().file().path();
    LinkWriter writer = links.writer(resolver, preferences);
    String shown = MentionLink.description(mention);
    Written written =
        target.entry().isPresent()
            ? writer.toEntry(from, target.entry().get(), shown)
            : writer.toFile(from, target.file(), shown);
    return switch (written) {
      case Written.Impossible _ -> new Made.Not("editor.link.impossible");
      case Written.Ready(String text) -> alone(from, mention, text);
      case Written.AfterIdentifier first -> {
        if (!content.files().get(first.file()).readOnlyReasons().isEmpty()) {
          yield first
              .otherwise()
              .map(text -> alone(from, mention, text))
              .orElse(new Made.Not("mentions.target-read-only"));
        }
        yield MentionLink.writing(mention, first.text())
            .<Made>map(edit -> withIdentifier(from, mention, first, edit))
            .orElse(new Made.Not("mentions.not-read"));
      }
    };
  }

  private static Made alone(Path from, Mention mention, String text) {
    return MentionLink.writing(mention, text)
        .<Made>map(edit -> {
          Optional<EntryRef> place = reference(mention.entry());
          return new Made.Change(
              part(from, (requests, _) -> List.of(request(requests, edit, from, place))),
              edit.name(),
              Optional.empty());
        })
        .orElse(new Made.Not("mentions.not-read"));
  }

  /** In one file it is one write; in two, a pair. */
  private static Made withIdentifier(
      Path from, Mention mention, Written.AfterIdentifier link, Operation edit) {
    Optional<EntryRef> target = reference(link.entry());
    Optional<EntryRef> place = reference(mention.entry());
    Part part;
    if (link.file().equals(from)) {
      Operation both =
          new InTurn(
              edit.name(),
              List.of(new InTurn.Step(target, link.operation()), new InTurn.Step(place, edit)));
      part = part(from, (requests, _) -> List.of(requests.onFile(both, from)));
    } else {
      part =
          part(
              from,
              (requests, _) ->
                  List.of(
                      request(requests, link.operation(), link.file(), target),
                      request(requests, edit, from, place)));
    }
    return new Made.Change(part, edit.name(), Optional.of(link.file()));
  }

  private static Part part(Path file, Part.Maker maker) {
    return new Part(file, 1, Optional.empty(), maker);
  }

  /** By the content: neither a new title nor a new identifier may take the place of another one. */
  private static Optional<EntryRef> reference(Optional<EntryInfo> entry) {
    return entry
        .map(SelectedEntry::new)
        .map(one -> EntryRef.captureByContent(one.file().document(), one.index()));
  }

  private static WriteRequest request(
      OperationRequests requests, Operation operation, Path file, Optional<EntryRef> entry) {
    return entry
        .map(one -> requests.onEntry(operation, file, one))
        .orElseGet(() -> requests.onFile(operation, file));
  }

  private void submit(Mentioned.Row row, Made.Change change, Runnable release) {
    Path from = row.mention().file().file().path();
    if (notes.isOpen()
        && notes.isUnsaved()
        && Stream.concat(Stream.of(from), change.target().stream())
            .anyMatch(file -> notes.file().filter(file::equals).isPresent())) {
      // The file would change under the text that is typed.
      refuse(row, messages.text("mentions.save-first", name(notes.file().orElseThrow())));
      release.run();
      return;
    }
    concerning(row, change.operation(), concern -> submit(change.part(), concern, false, release));
  }

  private void submit(Part part, Concern concern, boolean overriding, Runnable release) {
    Writer writer = session.writer();
    writer.submitParts(
        List.of(part),
        overriding,
        outcome -> {
          tell(outcome, concern, () -> writer.alone(again -> submit(part, concern, true, again)));
          release.run();
        });
  }

  private void tell(PartsOutcome outcome, Concern concern, Runnable overriding) {
    WriteBanners banners = new WriteBanners(messages, this::name, (_, _) -> overriding.run());
    switch (outcome) {
      case PartsOutcome.Made _ -> actions.settled(concern);
      case PartsOutcome.Rehearsed(List<Outcome.Rehearsed> previews) ->
          previews.forEach(actions::tell);
      case PartsOutcome.NotMade(List<Outcome> causes, boolean overridable) ->
          banners.notMade(causes, concern, overridable).ifPresent(window.banners()::show);
      case PartsOutcome.PartlyMade partly -> {
        // The identifier is written, and the link is not.
        partly.writes().forEach(write -> actions.wrote(write, Concern.ofFile(write.operation())));
        String reason = banners.reason(partly.cause());
        String text =
            switch (partly.stopped()) {
              case PairOutcome.HalfMade(_, var first, var second) ->
                  second.isPresent()
                      ? messages.text(
                          "mentions.half", name(first.file()), name(second.get().file()), reason)
                      : messages.text("mentions.half.uncertain", name(first.file()), reason);
              case PairOutcome.NotMade _, PairOutcome.Made _ -> reason;
            };
        window
            .banners()
            .show(
                new Banner(
                    Banner.Tone.UNCONFIRMED,
                    new Banner.Subject(
                        Banner.Subject.Kind.SEVERAL_ENTRIES, Optional.empty(), text, concern),
                    messages.text("mentions.half.title"),
                    text,
                    StructureActions.toProblems(window, partly.stopped())));
      }
    }
  }

  /** Whether an undo or a redo that stopped half way was that of a link and its identifier. */
  static boolean isOne(String operation) {
    return operation.equals("edit-body") || operation.equals("set-title");
  }

  /** Says that only the link or only its identifier was undone, or made again. */
  static void tellHalfUndone(
      MainWindow window,
      Messages messages,
      Function<Path, String> name,
      PairOutcome.HalfMade half) {
    WriteBanners banners = new WriteBanners(messages, name, (_, _) -> {});
    String changed = name.apply(half.first().file());
    String reason = banners.reason(half.second().orElse(half.first()));
    String text =
        half.second()
            .map(second ->
                messages.text("move.half-undone.text", changed, name.apply(second.file()), reason))
            .orElseGet(() -> messages.text("move.half-undone.uncertain", changed, reason));
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.UNCONFIRMED,
                new Banner.Subject(Banner.Subject.Kind.SEVERAL_ENTRIES, Optional.empty(), text),
                messages.text("structure.half-undone.title"),
                text,
                window.toProblem(half.pair())));
  }

  private void concerning(Mentioned.Row row, String operation, Consumer<Concern> then) {
    session
        .writer()
        .concerning(
            operation, row.mention().entry().map(SelectedEntry::new).stream().toList(), then);
  }

  private void refuse(Mentioned.Row row, String reason) {
    concerning(
        row,
        row.mention().inTitle() ? "set-title" : "edit-body",
        concern ->
            window
                .banners()
                .show(
                    new WriteBanners(messages, this::name, (_, _) -> {})
                        .refused(row.mention().file().file().path(), reason, concern)));
  }

  private String name(Path file) {
    return FileNames.of(session.stateProperty().get().content().roots(), file);
  }
}
