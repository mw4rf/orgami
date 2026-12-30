package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.MenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.UpkeepSheet;
import orgami.app.controls.UpkeepSheet.Into;
import orgami.app.controls.UpkeepSheet.Review;
import orgami.app.controls.UpkeepSheet.Wanted;
import orgami.app.i18n.Messages;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.app.write.Part;
import orgami.engine.index.Facet;
import orgami.engine.index.FileIndex;
import orgami.engine.operations.Operation;
import orgami.engine.operations.RemoveTag;
import orgami.engine.operations.RenameTag;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.TagUses;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.query.PreferenceMentions;
import orgami.engine.settings.OrgFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Changes a tag in every file that can be written: gives it another name, puts it into another tag,
 * or takes it away. A sheet says first what will change and what will not; it is one step to undo.
 */
final class TagActions {
  static final List<CommandId> ALL =
      List.of(CommandId.RENAME_TAG, CommandId.MERGE_TAG, CommandId.REMOVE_TAG);

  private static final Log LOG = Log.of(TagActions.class);

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final StructureActions changes;
  private final Background.Slot looking;
  private final BooleanProperty any = new SimpleBooleanProperty(this, "any");

  /** What {@link #any} was found in. */
  private WorkspaceContent content;

  /**
   * Where tags are written.
   *
   * @param writable the uses of each tag, by file that can be written
   * @param left the same for the others: archives, and files that are only read
   */
  private record Survey(
      SortedMap<Path, SortedMap<String, TagUses>> writable,
      SortedMap<Path, SortedMap<String, TagUses>> left) {
    static Survey of(WorkspaceContent content) {
      Survey survey = new Survey(new TreeMap<>(), new TreeMap<>());
      for (FileIndex index : content.index().files()) {
        OrgFile file = index.outline().file();
        SortedMap<String, TagUses> uses = TagUses.of(file);
        if (!uses.isEmpty()) {
          boolean writes = content.files().get(file.path()).readOnlyReasons().isEmpty();
          (writes ? survey.writable : survey.left).put(file.path(), uses);
        }
      }
      return survey;
    }

    static Map<Path, TagUses> with(Map<Path, SortedMap<String, TagUses>> files, String tag) {
      Map<Path, TagUses> found = new TreeMap<>();
      files.forEach((path, uses) -> {
        if (uses.containsKey(tag)) {
          found.put(path, uses.get(tag));
        }
      });
      return found;
    }

    List<String> tags() {
      TreeSet<String> tags = new TreeSet<>(String.CASE_INSENSITIVE_ORDER.thenComparing(it -> it));
      writable.values().forEach(uses -> tags.addAll(uses.keySet()));
      return List.copyOf(tags);
    }
  }

  private BiConsumer<String, String> onRenaming = (_, _) -> {};
  private BiConsumer<String, Optional<String>> onChanged = (_, _) -> {};

  /**
   * @param editing whether the note editor is open: its text may be that of one of the files
   */
  TagActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      StructureActions changes,
      ObservableBooleanValue editing) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.changes = changes;
    this.looking = background.slot();
    for (CommandId id : ALL) {
      window
          .commands()
          .on(
              id,
              () -> ask(id, Optional.empty()),
              actions
                  .available()
                  .and(any)
                  .and(Bindings.not(changes.busyProperty()))
                  .and(Bindings.not(editing)),
              messages.text("palette.reason.no-tag"));
    }
    session.stateProperty().subscribe(this::look);
  }

  private void look(SessionState state) {
    if (state.content() != content) {
      content = state.content();
      any.set(
          !content.index().counts(Facet.TAG).isEmpty()
              && content.files().values().stream()
                  .anyMatch(file -> file.readOnlyReasons().isEmpty()));
    }
  }

  /** Receives a tag and its new name before anything is written, which may still be refused. */
  void setOnRenaming(BiConsumer<String, String> action) {
    onRenaming = action;
  }

  /** Receives a tag that was changed everywhere, with its new name if it was not removed. */
  void setOnChanged(BiConsumer<String, Optional<String>> action) {
    onChanged = action;
  }

  /** Makes the lines of the menu of a tag. */
  List<MenuItem> menu(String tag) {
    return ALL.stream()
        .map(id -> {
          Command command = window.commands().get(id);
          MenuItem item = new MenuItem(messages.text(id.messageKey()));
          item.setMnemonicParsing(false);
          item.setDisable(command.disabled().get());
          item.setOnAction(_ -> ask(id, Optional.of(tag)));
          return item;
        })
        .toList();
  }

  private void survey(Consumer<Survey> next) {
    WorkspaceContent now = session.stateProperty().get().content();
    looking.submit(
        () -> Survey.of(now),
        next,
        // Its message may hold a text of a file.
        failure -> LOG.error("The tags could not be read: {0}", LogValue.type(failure)));
  }

  private void ask(CommandId id, Optional<String> tag) {
    survey(survey -> {
      List<String> tags = survey.tags();
      if (tags.isEmpty() || !actions.available().get()) {
        return;
      }
      actions.<Optional<Wanted>>open(
          given -> given.ifPresent(wanted -> change(id, wanted)),
          answer ->
              new UpkeepSheet(
                  messages,
                  "upkeep." + id.action(),
                  switch (id) {
                    case RENAME_TAG -> Into.NAME;
                    case MERGE_TAG -> Into.OTHER;
                    default -> Into.NOTHING;
                  },
                  tags,
                  tag,
                  wanted -> review(id, survey, tags, wanted),
                  answer));
    });
  }

  private static Operation operation(CommandId id, Wanted wanted) {
    return id == CommandId.REMOVE_TAG
        ? new RemoveTag(wanted.word())
        : new RenameTag(wanted.word(), wanted.into());
  }

  // --- What the sheet says ---------------------------------------------------

  private Review review(CommandId id, Survey survey, List<String> tags, Wanted wanted) {
    String into = wanted.into();
    if (id != CommandId.REMOVE_TAG && !into.isEmpty() && !SetTags.isTag(into)) {
      return new Review(messages.text("operation.invalid-tag"), false);
    }
    SessionState state = session.stateProperty().get();
    Map<Path, TagUses> found = Survey.with(survey.writable(), wanted.word());
    TagUses uses = found.values().stream().reduce(new TagUses(0, 0), TagUses::plus);
    List<String> text = new ArrayList<>();
    text.add(
        found.isEmpty()
            ? messages.text("upkeep.tag.nowhere")
            : messages.text(
                "upkeep.counted",
                messages.count("upkeep.tag.entries", uses.entries()),
                messages.count("upkeep.files", found.size())));
    if (uses.lines() > 0) {
      text.add(messages.count("upkeep.tag.lines", uses.lines()));
    }
    boolean same = into.equals(wanted.word());
    if (!same && tags.contains(into)) {
      text.add(messages.text("upkeep.tag.both"));
    }
    Map<Path, TagUses> left = Survey.with(survey.left(), wanted.word());
    if (!left.isEmpty()) {
      text.add(messages.text("upkeep.left", changes.names(List.copyOf(left.keySet()))));
    }
    List<String> mentions =
        PreferenceMentions.ofTag(
            session.documentProperty().get().orElse(PreferencesDocument.EMPTY), wanted.word());
    if (!mentions.isEmpty()) {
      text.add(messages.text("upkeep.preferences", String.join(", ", mentions)));
    }
    if (state.preferences().safety().dryRun()) {
      text.add(messages.text("write.blocked.dry-run"));
    }
    return new Review(
        String.join("\n", text),
        !found.isEmpty() && (id == CommandId.REMOVE_TAG || !into.isEmpty() && !same));
  }

  // --- The change ------------------------------------------------------------

  /** The files are looked at again: the user may have taken time, and every one is meant. */
  private void change(CommandId id, Wanted wanted) {
    Operation operation = operation(id, wanted);
    WorkspaceContent now = session.stateProperty().get().content();
    survey(survey -> {
      List<Part> parts = new ArrayList<>();
      Survey.with(survey.writable(), wanted.word())
          .forEach((path, uses) ->
              now.outline(path)
                  .ifPresent(outline ->
                      parts.add(
                          new Part(
                              path,
                              uses.entries(),
                              Optional.empty(),
                              (requests, _) ->
                                  List.of(
                                      requests.onEntriesOf(
                                          operation, path, outline.file().document()))))));
      if (!parts.isEmpty()) {
        if (id != CommandId.REMOVE_TAG) {
          onRenaming.accept(wanted.word(), wanted.into());
        }
        changes.submitFiles(
            operation.name(),
            parts,
            () ->
                onChanged.accept(
                    wanted.word(),
                    id == CommandId.REMOVE_TAG ? Optional.empty() : Optional.of(wanted.into())));
      }
    });
  }
}
