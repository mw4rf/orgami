package orgami.app.shell;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.app.editor.org.LinkText;
import orgami.app.i18n.Messages;
import orgami.app.links.AttachedFile;
import orgami.app.links.LinkedFiles;
import orgami.app.links.PlaceNames;
import orgami.app.links.WebAddress;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.note.LinkCommands;
import orgami.app.note.LinkSheet;
import orgami.app.note.Passage;
import orgami.app.platform.LinkOpener;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.app.write.CaptureForm;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.NewIdentifiers;
import orgami.engine.links.LinkCompletion;
import orgami.engine.links.LinkCompletion.Candidate;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.LinkResolver.NoteName;
import orgami.engine.links.LinkWriter;
import orgami.engine.links.LinkWriter.Written;
import orgami.engine.links.Resolution;
import orgami.engine.links.Resolution.Found;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.EntryRef;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.WriteResult;

/**
 * The links of the text that is edited: where they lead, and new ones. A link to the web or to a
 * mail address goes to the system; whatever else leaves the workspace is refused, and orgami never
 * runs code from a link. Used on the JavaFX Application Thread.
 */
final class LinkActions implements LinkCommands {
  private static final Log LOG = Log.of(LinkActions.class);

  /** Org runs what these links hold. */
  private static final Set<String> CODE = Set.of("shell", "elisp");

  /** The type of the links whose files are in the folder of an entry. */
  private static final String ATTACHMENT = "attachment";

  private final MainWindow window;
  private final Session session;
  private final Background background;

  /** A link that was not inserted, as its identifier was refused, and what that was for. */
  private record Waiting(Concern concern, Place place) {}

  /** How much of an address is shown. */
  private static final int SHOWN = 160;

  private final Messages messages;
  private final EntryActions actions;
  private final BiConsumer<Found, String> goTo;
  private final WorkspaceLinks links;
  private final Background.Slot following;
  private LinkOpener opener = LinkOpener.NONE;
  private BiConsumer<Path, Optional<String>> onMissingNote = (_, _) -> {};
  private BiConsumer<Path, String> onMissingName = (_, _) -> {};
  private Consumer<LocalDate> onDay = _ -> {};
  private Supplier<UUID> identifiers = UUID::randomUUID;

  /**
   * @param goTo goes to a place of the files, and says something there unless it is empty
   */
  private Optional<Waiting> waiting = Optional.empty();

  LinkActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      BiConsumer<Found, String> goTo) {
    this.window = window;
    this.session = session;
    this.background = background;
    this.messages = messages;
    this.actions = actions;
    actions.setOnWritten(this::written);
    this.goTo = goTo;
    this.links = new WorkspaceLinks(session.home(), () -> state().preferences().notes());
    this.following = background.slot();
  }

  /** Sets what opens an address outside of orgami. */
  void setOpener(LinkOpener value) {
    opener = value;
  }

  /**
   * Sets what is done when a link names a note that is not there, in place of saying why it leads
   * nowhere.
   *
   * @param action gets the file, and the text that the link shows if it can be a title
   */
  void setOnMissingNote(BiConsumer<Path, Optional<String>> action) {
    onMissingNote = action;
  }

  /**
   * Sets what is done when a link names a note only, and no note has the name.
   *
   * @param action gets the file that has the link, and the name
   */
  void setOnMissingName(BiConsumer<Path, String> action) {
    onMissingName = action;
  }

  /** Sets what goes to a day that a link leads to, whether it has a note or not. */
  void setOnDay(Consumer<LocalDate> action) {
    onDay = action;
  }

  @Override
  public void goTo(LocalDate day) {
    onDay.accept(day);
  }

  /** What the links of the files lead to. */
  WorkspaceLinks workspace() {
    return links;
  }

  /** Sets where the new identifiers come from. */
  void setIdentifiers(Supplier<UUID> source) {
    identifiers = source;
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  private Consumer<Throwable> failed(Consumer<String> tell) {
    return failure -> {
      // The message of an exception may hold a text of a file.
      LOG.error("A link could not be looked up: {0}", LogValue.type(failure));
      tell.accept(messages.text("editor.link.failed"));
    };
  }

  // --- Following -------------------------------------------------------------

  /**
   * Where a link leads.
   *
   * @param day the day that it leads to, before anything else
   * @param other the file that was taken for the one that the link names
   * @param missing the note that the link names by its path, if it could be made
   * @param name what the link means by its name only, if it is one
   */
  private record Followed(
      Optional<LocalDate> day,
      Resolution resolution,
      Optional<Path> other,
      Optional<Attached> attached,
      Optional<Path> missing,
      Optional<NoteName> name) {
    Followed(Resolution resolution, Optional<Path> other, Optional<NoteName> name) {
      this(Optional.empty(), resolution, other, Optional.empty(), Optional.empty(), name);
    }

    static Followed toDay(LocalDate day, Resolution resolution) {
      return new Followed(
          Optional.of(day),
          resolution,
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty());
    }

    /** The name of a note that could be made. */
    Optional<String> missingName() {
      return name.filter(one -> one.notes().isEmpty()).map(NoteName::name);
    }
  }

  /**
   * Returns the file of a link that leads nowhere if it would be a note: nothing is there, and it
   * is in a folder of notes that exists or that New Note may make. In the background.
   */
  private static Optional<Path> missingNote(Resolution resolution, SessionState state) {
    if (!(resolution instanceof Resolution.Unresolved(var reason, Optional<Path> path))
        || reason != Resolution.Unresolved.Reason.NOT_A_WORKSPACE_FILE) {
      return Optional.empty();
    }
    List<Path> folders = Notes.folders(state.content().roots(), state.preferences().notes());
    return path.filter(file -> folders.stream().anyMatch(file.getParent()::startsWith))
        .filter(file -> file.getFileName().toString().matches("(?s).+\\.org"))
        .filter(file -> Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
        .filter(file ->
            Files.isDirectory(file.getParent())
                || isNamed(file.getParent(), folders, state.preferences().notes()));
  }

  /** Whether the preferences name a folder for new notes: orgami makes no other one. */
  private static boolean isNamed(Path folder, List<Path> folders, NotePreferences preferences) {
    return folders.contains(folder)
        || preferences.kinds().stream()
            .anyMatch(kind ->
                folders.stream()
                    .anyMatch(root -> {
                      try {
                        return Notes.folder(root, kind).equals(folder);
                      } catch (InvalidPathException e) {
                        return false;
                      }
                    }));
  }

  /** What a link shows, unless it has more than words: a title would have its markup. */
  private static Optional<String> shown(LinkText link) {
    return link.link()
        .description()
        .map(span -> SourceText.of(link.source().text(span)))
        .filter(text -> InlineParser.all(text, new Span(0, text.length())).isEmpty())
        .map(text -> text.text().strip().replaceAll("\\s+", " "))
        .filter(text -> !text.isEmpty());
  }

  /**
   * An attached file.
   *
   * @param look whether it may be opened, if it is there
   */
  private record Attached(LinkedFiles.Place place, Optional<AttachedFile.Look> look) {}

  private static Followed followed(
      LinkResolver resolver, LinkedFiles files, AttachedFile rule, Passage passage, LinkText link) {
    Path from = passage.path();
    Resolution resolution = resolver.resolve(from, link.source(), link.link());
    Optional<LocalDate> day = resolver.day(from, link.source(), link.link());
    if (day.isPresent()) {
      return Followed.toDay(day.get(), resolution);
    }
    return resolution instanceof Resolution.External(String type, String path)
            && type.equals(ATTACHMENT)
        ? attached(resolver, files, rule, passage, link, path)
        : new Followed(
            resolution,
            resolver.otherName(from, link.source(), link.link()),
            resolver.noteName(from, link.source(), link.link()));
  }

  /** An Org file is opened here, at the place that follows {@code ::}, and any other elsewhere. */
  private static Followed attached(
      LinkResolver resolver,
      LinkedFiles files,
      AttachedFile rule,
      Passage passage,
      LinkText link,
      String path) {
    int option = path.indexOf("::");
    String name = option < 0 ? path : path.substring(0, option);
    LinkedFiles.Place place =
        files.attachment(passage.path(), passage.holder(link.properties()), name);
    if (place instanceof LinkedFiles.Place.Found found
        && resolver.index().workspace().file(found.named()).isPresent()) {
      String target = "file:" + found.named() + (option < 0 ? "" : path.substring(option));
      SourceText text = SourceText.of(LinkWriter.text(target, ""));
      Optional<Resolution> inside =
          InlineParser.parse(text, new Span(0, text.length())).stream()
              .filter(Link.class::isInstance)
              .findFirst()
              .map(one -> resolver.resolve(passage.path(), text, (Link) one));
      if (inside.isPresent()) {
        return new Followed(inside.get(), Optional.empty(), Optional.empty());
      }
    }
    Optional<AttachedFile.Look> look =
        place instanceof LinkedFiles.Place.Found(Path named, _)
            ? Optional.of(rule.look(named))
            : Optional.empty();
    return new Followed(
        Optional.empty(),
        new Resolution.External(ATTACHMENT, name),
        Optional.empty(),
        Optional.of(new Attached(place, look)),
        Optional.empty(),
        Optional.empty());
  }

  @Override
  public void follow(Passage passage, String typed, LinkText link, Consumer<String> tell) {
    follow(passage, typed, link, tell, goTo);
  }

  /** The same for an earlier version of a note: it makes no link and offers no new note. */
  LinkCommands onlyFollowing() {
    return new LinkCommands() {
      @Override
      public void follow(Passage passage, String typed, LinkText link, Consumer<String> tell) {
        followOnly(passage, link, tell);
      }

      @Override
      public void ask(
          Passage passage, BooleanSupplier unsaved, String selected, LinkCommands.Place place) {
        place.leave("");
      }

      @Override
      public void goTo(LocalDate day) {
        LinkActions.this.goTo(day);
      }
    };
  }

  /** Does the same for a link of a text that is only looked at: nothing is offered. */
  void followOnly(Passage passage, LinkText link, Consumer<String> tell) {
    follow(passage, passage.text(), link, tell, goTo, false);
  }

  /**
   * Does the same for a link that is read on a page.
   *
   * @param destination goes to a place of the files, and says something there unless it is empty
   */
  void follow(
      Passage passage,
      String typed,
      LinkText link,
      Consumer<String> tell,
      BiConsumer<Found, String> destination) {
    follow(passage, typed, link, tell, destination, true);
  }

  /**
   * @param offers whether to offer a note that is not there
   */
  private void follow(
      Passage passage,
      String typed,
      LinkText link,
      Consumer<String> tell,
      BiConsumer<Found, String> destination,
      boolean offers) {
    SessionState now = state();
    Preferences preferences = now.preferences();
    AttachedFile rule = AttachedFile.of(now);
    LinkedFiles files =
        new LinkedFiles(now.content().roots(), session.home(), preferences.attach().directory());
    links.ask(
        following,
        now.content(),
        resolver -> {
          Followed found =
              followed(
                  passage.text().equals(typed)
                      ? resolver
                      : resolver.with(passage.with(typed, preferences)),
                  files,
                  rule,
                  passage,
                  link);
          return offers && found.day().isEmpty()
              ? new Followed(
                  Optional.empty(),
                  found.resolution(),
                  found.other(),
                  found.attached(),
                  missingNote(found.resolution(), now),
                  found.name())
              : found;
        },
        followed -> {
          if (followed.day().isPresent()) {
            onDay.accept(followed.day().get());
            return;
          }
          switch (followed.resolution()) {
            case Found place -> destination.accept(place, taken(followed, now.content()));
            case Resolution.External(String type, String path) ->
                followed
                    .attached()
                    .ifPresentOrElse(
                        file -> openFile(file, path, tell), () -> open(type, path, tell));
            case Resolution.Unresolved unresolved -> {
              if (followed.missing().isPresent()) {
                onMissingNote.accept(followed.missing().get(), shown(link));
                return;
              }
              // Without a folder for notes the name could only be one of the file.
              Optional<String> name =
                  followed.missingName().filter(_ -> !links.noteFolders(now.content()).isEmpty());
              if (offers && name.isPresent()) {
                onMissingName.accept(passage.path(), name.get());
              } else {
                tell.accept(
                    name.map(one -> messages.text("editor.link.no-note", one))
                        .orElseGet(() -> reason(unresolved)));
              }
            }
          }
        },
        failed(tell));
  }

  /** What is to be said of the place that a link was taken to mean; empty if it is certain. */
  private String taken(Followed followed, WorkspaceContent content) {
    return followed
        .other()
        .map(file -> messages.text("editor.link.other-name", file.getFileName()))
        .or(() ->
            followed
                .name()
                .filter(name -> !name.isCertain())
                .map(name ->
                    messages.text(
                        "editor.link.several-notes",
                        messages.whole(name.notes().size()),
                        name.name(),
                        FileNames.of(content.roots(), name.notes().getFirst()))))
        .orElse("");
  }

  private void openFile(Attached file, String path, Consumer<String> tell) {
    tell.accept(
        switch (file.look().orElse(null)) {
          case null ->
              messages.text(
                  file.place() instanceof LinkedFiles.Place.Outside
                      ? "editor.link.attached.outside"
                      : "editor.link.attached.missing",
                  path);
          case AttachedFile.Look.Allowed(Path real) -> {
            opener.openFile(real);
            yield messages.text("editor.link.opened", path);
          }
          case AttachedFile.Look.Refused(AttachedFile.Reason reason, String extension) ->
              switch (reason) {
                case NO_FILE -> messages.text("editor.link.attached.no-file", path);
                case OUTSIDE -> messages.text("editor.link.attached.outside", path);
                // Without the name: it would mix up the sentence.
                case MISLEADING_NAME -> messages.text("editor.link.attached.misleading");
                case NO_EXTENSION -> messages.text("editor.link.attached.no-extension", path);
                case PROGRAM -> messages.text("editor.link.attached.program", path, extension);
                case NOT_ALLOWED ->
                    messages.text("editor.link.attached.not-allowed", path, extension);
              };
        });
  }

  private void open(String type, String path, Consumer<String> tell) {
    if (CODE.contains(type)) {
      tell.accept(messages.text("editor.link.code", type));
    } else if (!WebAddress.isOpened(type)) {
      tell.accept(messages.text("editor.link.other-type", type));
    } else {
      Optional<URI> address = WebAddress.of(type, path);
      if (address.isPresent()) {
        // Its text may have said something else.
        tell.accept(messages.text("editor.link.opened", shortened(address.get())));
        opener.open(address.get());
      } else if (WebAddress.attaches(type, path)) {
        tell.accept(messages.text("editor.link.attachment"));
      } else {
        tell.accept(
            WebAddress.hostAfterName(type, path)
                .map(host -> messages.text("editor.link.name-before-host", host))
                .orElseGet(() -> messages.text("editor.link.no-address")));
      }
    }
  }

  /** Never without the end of the host, which says where it leads. */
  private static String shortened(URI address) {
    String text = address.toString();
    int host =
        address.getHost() == null
            ? 0
            : text.indexOf(address.getHost()) + address.getHost().length();
    int length = Math.max(SHOWN, host);
    return text.length() <= length ? text : text.substring(0, length) + "…";
  }

  private String reason(Resolution.Unresolved unresolved) {
    String key =
        "editor.link." + unresolved.reason().name().toLowerCase(Locale.ROOT).replace('_', '-');
    return unresolved
        .path()
        .map(path -> messages.text(key + ".named", path))
        .orElseGet(() -> messages.text(key));
  }

  // --- New links -------------------------------------------------------------

  @Override
  public void ask(Passage passage, BooleanSupplier unsaved, String selected, Place place) {
    WorkspaceContent content = state().content();
    AtomicReference<LinkCompletion> completion = new AtomicReference<>();
    Background.Slot searching = background.slot();
    LinkSheet.Search search =
        (typed, _, found) ->
            searching.submit(
                () -> {
                  if (completion.get() == null) {
                    completion.set(LinkCompletion.of(content.index(), content.roots()));
                  }
                  // Its title and its identifier may both find an entry.
                  Set<Object> known = new HashSet<>();
                  return completion
                      .get()
                      .candidates(typed, passage.path(), LinkSheet.LIMIT)
                      .stream()
                      .filter(one ->
                          known.add(one.entry().<Object>map(entry -> entry).orElseGet(one::file)))
                      .map(candidate -> row(candidate, content))
                      .toList();
                },
                found,
                failure -> {
                  LOG.error("The places could not be found: {0}", LogValue.type(failure));
                  found.accept(List.of());
                });
    actions.<Optional<LinkSheet.Choice>>open(
        chosen -> {
          searching.cancel();
          chosen.ifPresentOrElse(
              choice ->
                  write(
                      passage,
                      unsaved,
                      choice.candidate().orElseThrow().file(),
                      choice.candidate().orElseThrow().entry(),
                      choice.shown(),
                      place),
              () -> place.leave(""));
        },
        answer -> new LinkSheet(messages, selected, search, answer));
  }

  private static LinkSheet.Row row(Candidate candidate, WorkspaceContent content) {
    String place = PlaceNames.place(candidate.file(), candidate.entry(), content);
    return new LinkSheet.Row(
        PlaceNames.name(candidate.file(), candidate.entry(), content),
        candidate.kind() == LinkCompletion.Kind.IDENTIFIER
            ? PlaceNames.join(List.of(candidate.text(), place))
            : place,
        Optional.of(candidate));
  }

  /**
   * Writes a link to an entry or to a file. An identifier that it needs is written first, as a
   * change of its own; if it is not, there is no link: it would lead nowhere.
   *
   * @param shown blank for the name of the place
   */
  void write(
      Passage passage,
      BooleanSupplier unsaved,
      Path file,
      Optional<EntryInfo> chosen,
      String shown,
      Place place) {
    SessionState now = state();
    WorkspaceContent content = now.content();
    // The files may have changed while the user was choosing.
    Optional<EntryInfo> entry =
        chosen
            .flatMap(one -> CaptureForm.follow(new SelectedEntry(one), content))
            .map(SelectedEntry::info);
    if (content.outline(file).isEmpty() || entry.isPresent() != chosen.isPresent()) {
      place.leave(messages.text("editor.link.gone"));
      return;
    }
    String text = shown.isBlank() ? PlaceNames.name(file, entry, content) : shown;
    write(
        passage,
        unsaved,
        content,
        resolver -> written(resolver, now.preferences(), passage.path(), file, entry, text),
        place,
        saved -> write(saved, unsaved, file, entry.map(this::afterSave), shown, place));
  }

  /**
   * Finds an entry of the text that was saved. Its own text may be what has changed: it is then the
   * only one of its name, before and after, or it is not found.
   */
  private EntryInfo afterSave(EntryInfo entry) {
    WorkspaceContent content = state().content();
    if (CaptureForm.follow(new SelectedEntry(entry), content).isPresent()) {
      return entry;
    }
    List<EntryInfo> now =
        content
            .outline(entry.file().path())
            .map(outline -> namesakes(entry, outline.entries()))
            .orElseGet(List::of);
    return now.size() == 1 && namesakes(entry, FileOutline.of(entry.file()).entries()).size() == 1
        ? now.getFirst()
        : entry;
  }

  private static List<EntryInfo> namesakes(EntryInfo entry, List<EntryInfo> all) {
    return all.stream()
        .filter(one ->
            one.title().equals(entry.title()) && one.outlinePath().equals(entry.outlinePath()))
        .toList();
  }

  /** Writes a link to a day as {@link LinkWriter#toDay} does, with the date in words. */
  void write(Passage passage, BooleanSupplier unsaved, LocalDate day, Place place) {
    SessionState now = state();
    String date = new DateWords(messages, now.today()).full(day);
    write(
        passage,
        unsaved,
        now.content(),
        resolver -> writer(resolver, now.preferences()).toDay(passage.path(), day, "", date),
        place,
        saved -> write(saved, unsaved, day, place));
  }

  /**
   * @param again does all of it once more, with what is open as it was saved
   */
  private void write(
      Passage passage,
      BooleanSupplier unsaved,
      WorkspaceContent content,
      Function<LinkResolver, Written> work,
      Place place,
      Consumer<Passage> again) {
    links.ask(
        // Its own slot: a link that is written next must not be the end of this one.
        background.slot(),
        content,
        work,
        link -> {
          switch (link) {
            case Written.Ready(String ready) -> insert(ready, place);
            case Written.Impossible _ -> place.leave(messages.text("editor.link.impossible"));
            case Written.AfterIdentifier first -> identify(passage, unsaved, first, place, again);
          }
        },
        failed(place::leave));
  }

  private Written written(
      LinkResolver resolver,
      Preferences preferences,
      Path from,
      Path file,
      Optional<EntryInfo> entry,
      String shown) {
    LinkWriter writer = writer(resolver, preferences);
    return entry.isPresent()
        ? writer.toEntry(from, entry.get(), shown)
        : writer.toFile(from, file, shown);
  }

  /** Returns what writes links, with new identifiers if they need any. */
  LinkWriter writer(LinkResolver resolver, Preferences preferences) {
    return new LinkWriter(
        resolver,
        preferences,
        new NewIdentifiers(identifiers, preferences.ids(), resolver.index().workspace()));
  }

  private static void insert(String link, Place place) {
    place.obstacle(link).ifPresentOrElse(place::leave, () -> place.insert(link));
  }

  /**
   * The user has had a refused identifier written after all, from its banner. The place of the link
   * may be another one since: the user asks again.
   */
  private void written(Concern concern) {
    waiting
        .filter(link -> link.concern() == concern)
        .ifPresent(link -> {
          waiting = Optional.empty();
          link.place().leave(messages.text("editor.link.identifier-later"));
        });
  }

  private void identify(
      Passage passage,
      BooleanSupplier unsaved,
      Written.AfterIdentifier link,
      Place place,
      Consumer<Passage> again) {
    Optional<String> obstacle = place.obstacle(link.text());
    if (obstacle.isPresent()) {
      place.leave(obstacle.get());
      return;
    }
    if (link.file().equals(passage.path()) && unsaved.getAsBoolean()) {
      // The file would change under the text that is typed.
      if (!place.save(again)) {
        place.leave(messages.text("editor.link.save-first"));
      }
      return;
    }
    var writer = session.writer();
    writer.save(
        link.file(),
        requests ->
            link.entry()
                .map(SelectedEntry::new)
                .map(entry ->
                    requests.onEntry(
                        link.operation(),
                        link.file(),
                        EntryRef.captureByContent(entry.file().document(), entry.index())))
                .orElseGet(() -> requests.onFile(link.operation(), link.file())),
        outcome -> {
          // The entry is the one of another file, maybe: the banner names it.
          writer.concerning(
              link.operation().name(),
              link.entry().map(SelectedEntry::new).stream().toList(),
              concern -> {
                waiting =
                    outcome instanceof Outcome.Finished finished
                            && finished.overriding().isPresent()
                        ? Optional.of(new Waiting(concern, place))
                        : Optional.empty();
                actions.tell(outcome, concern);
              });
          if (outcome instanceof Outcome.Finished finished
              && finished.result() instanceof WriteResult.Written) {
            place.insert(link.text());
          } else if (outcome instanceof Outcome.Rehearsed && outcome.goesOn()) {
            place.leave(messages.text("editor.link.dry-run"));
          } else {
            place.leave(messages.text("editor.link.no-identifier", actions.reason(outcome)));
          }
        });
  }
}
