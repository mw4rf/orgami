package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.controls.UpkeepSheet;
import orgami.app.controls.UpkeepSheet.Into;
import orgami.app.controls.UpkeepSheet.Review;
import orgami.app.controls.UpkeepSheet.Wanted;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.Banner;
import orgami.app.session.EditOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.Part;
import orgami.engine.index.FileIndex;
import orgami.engine.operations.KeywordUses;
import orgami.engine.operations.RenameKeyword;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.KeywordChanges;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.TodoPreferences;
import orgami.engine.query.PreferenceMentions;
import orgami.engine.settings.OrgFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Gives a task keyword another name in every file that can be written, and in the preferences if
 * the user wants it. A file that declares keywords has its own; the others have those of the
 * preferences, and change only with them. The files are one step to undo.
 */
final class KeywordActions {
  private static final Log LOG = Log.of(KeywordActions.class);
  private static final String KEYS = "upkeep.rename-keyword";

  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final StructureActions changes;
  private final Background.Slot looking;
  private final BooleanProperty any = new SimpleBooleanProperty(this, "any");

  /** What {@link #any} was found in. */
  private WorkspaceContent content;

  /**
   * A file with the keywords that it writes.
   *
   * @param declares whether it has keywords of its own, and none of the preferences
   */
  private record Found(
      OrgFile file, boolean writable, boolean declares, SortedMap<String, KeywordUses> uses) {
    boolean has(String word) {
      return uses.containsKey(word);
    }

    int entries(String word) {
      return has(word) ? uses.get(word).entries() : 0;
    }

    boolean changes(Wanted wanted) {
      return writable && has(wanted.word()) && (declares || wanted.option());
    }
  }

  /**
   * @param editing whether the note editor is open: its text may be that of one of the files
   */
  KeywordActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      StructureActions changes,
      ObservableBooleanValue editing) {
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.changes = changes;
    this.looking = background.slot();
    window
        .commands()
        .on(
            CommandId.RENAME_KEYWORD,
            this::ask,
            actions
                .available()
                .and(any)
                .and(Bindings.not(changes.busyProperty()))
                .and(Bindings.not(editing)),
            messages.text("palette.reason.no-keyword"));
    session.stateProperty().subscribe(this::look);
  }

  private void look(SessionState state) {
    if (state.content() != content) {
      content = state.content();
      any.set(
          content.index().files().stream()
                  .flatMap(file -> file.outline().entries().stream())
                  .anyMatch(entry -> entry.keyword().isPresent())
              && content.files().values().stream()
                  .anyMatch(file -> file.readOnlyReasons().isEmpty()));
    }
  }

  private PreferencesDocument document() {
    return session.documentProperty().get().orElse(PreferencesDocument.EMPTY);
  }

  private static List<Found> survey(WorkspaceContent content) {
    List<Found> found = new ArrayList<>();
    for (FileIndex index : content.index().files()) {
      OrgFile file = index.outline().file();
      found.add(
          new Found(
              file,
              content.files().get(file.path()).readOnlyReasons().isEmpty(),
              RenameKeyword.declaresKeywords(file),
              KeywordUses.of(file)));
    }
    return found;
  }

  private void survey(Consumer<List<Found>> next) {
    WorkspaceContent now = session.stateProperty().get().content();
    looking.submit(
        () -> survey(now),
        next,
        // Its message may hold a text of a file.
        failure -> LOG.error("The keywords could not be read: {0}", LogValue.type(failure)));
  }

  /** Returns the keywords of the preferences, then those that only files have. */
  private Set<String> ofPreferences() {
    Set<String> words = new LinkedHashSet<>();
    for (TodoPreferences.Sequence sequence : document().result().preferences().todo().sequences()) {
      words.addAll(sequence.active());
      words.addAll(sequence.done());
    }
    return words;
  }

  private void ask() {
    survey(found -> {
      Set<String> standard = ofPreferences();
      Set<String> words = new LinkedHashSet<>(standard);
      found.stream().filter(Found::writable).forEach(file -> words.addAll(file.uses().keySet()));
      if (words.isEmpty() || !actions.available().get()) {
        return;
      }
      actions.<Optional<Wanted>>open(
          given -> given.ifPresent(this::change),
          answer -> {
            UpkeepSheet sheet =
                new UpkeepSheet(
                    messages,
                    KEYS,
                    Into.NAME,
                    List.copyOf(words),
                    Optional.empty(),
                    wanted -> review(found, standard, wanted),
                    answer);
            sheet.addOption(messages.text(KEYS + ".option"), standard::contains);
            return sheet;
          });
    });
  }

  // --- What the sheet says ---------------------------------------------------

  private Review review(List<Found> found, Set<String> standard, Wanted wanted) {
    String word = wanted.word();
    String into = wanted.into();
    boolean same = into.equals(word);
    if (!into.isEmpty() && !same) {
      Optional<String> problem = problem(found, standard, wanted);
      if (problem.isPresent()) {
        return new Review(problem.get(), false);
      }
    }
    List<Found> changing = found.stream().filter(file -> file.changes(wanted)).toList();
    KeywordUses uses =
        changing.stream()
            .map(file -> file.uses().get(word))
            .reduce(new KeywordUses(0, 0), KeywordUses::plus);
    List<String> text = new ArrayList<>();
    text.add(
        changing.isEmpty()
            ? messages.text("upkeep.keyword.nowhere")
            : messages.text(
                "upkeep.counted",
                messages.count("upkeep.keyword.entries", uses.entries()),
                messages.count("upkeep.files", changing.size())));
    count(text, "upkeep.keyword.lines", uses.lines());
    // Those that have the keyword from the preferences.
    Predicate<Found> follows = file -> !file.declares();
    if (wanted.option()) {
      count(text, "upkeep.keyword.lost", entries(found, follows.and(it -> !it.writable()), word));
    } else {
      count(text, "upkeep.keyword.kept", entries(found, follows, word));
    }
    List<Path> left =
        found.stream()
            .filter(file -> !file.writable() && file.declares() && file.has(word))
            .map(file -> file.file().path())
            .toList();
    if (!left.isEmpty()) {
      text.add(messages.text("upkeep.left", changes.names(left)));
    }
    List<String> mentions = PreferenceMentions.ofKeyword(document(), word);
    if (!mentions.isEmpty()) {
      text.add(messages.text("upkeep.preferences", String.join(", ", mentions)));
    }
    text.add(messages.text("upkeep.keyword.log"));
    if (isDryRun()) {
      text.add(messages.text("write.blocked.dry-run"));
    } else if (wanted.option()) {
      text.add(messages.text("upkeep.keyword.undo"));
    }
    return new Review(
        String.join("\n", text),
        !into.isEmpty() && !same && (!changing.isEmpty() || wanted.option() && !isDryRun()));
  }

  private boolean isDryRun() {
    return session.stateProperty().get().preferences().safety().dryRun();
  }

  private void count(List<String> text, String key, int number) {
    if (number > 0) {
      text.add(messages.count(key, number));
    }
  }

  private static int entries(List<Found> found, Predicate<Found> which, String word) {
    return found.stream().filter(which).mapToInt(file -> file.entries(word)).sum();
  }

  /** Returns why the new word cannot be one in some file that would have it. */
  private Optional<String> problem(List<Found> found, Set<String> standard, Wanted wanted) {
    if (!RenameKeyword.isKeyword(wanted.into())) {
      return Optional.of(messages.text("operation.invalid-keyword"));
    }
    List<Found> having =
        found.stream()
            .filter(file -> file.changes(wanted) || wanted.option() && !file.declares())
            .toList();
    if (wanted.option() && standard.contains(wanted.into())
        || having.stream()
            .anyMatch(file -> file.file().settings().keywords().contains(wanted.into()))) {
      return Optional.of(messages.text("operation.keyword-exists"));
    }
    int titles =
        having.stream()
            .mapToInt(file -> RenameKeyword.titlesBeginningWith(file.file(), wanted.into()))
            .sum();
    return titles == 0
        ? Optional.empty()
        : Optional.of(messages.count("upkeep.keyword.titles", titles));
  }

  // --- The change ------------------------------------------------------------

  /** The files are looked at again: the user may have taken time, and every one is meant. */
  private void change(Wanted wanted) {
    if (wanted.option() && refused(document(), wanted)) {
      return;
    }
    RenameKeyword operation = new RenameKeyword(wanted.word(), wanted.into(), wanted.option());
    survey(found -> {
      List<Part> parts =
          found.stream()
              .filter(file -> file.changes(wanted))
              .map(file ->
                  new Part(
                      file.file().path(),
                      file.entries(wanted.word()),
                      Optional.empty(),
                      (requests, _) ->
                          List.of(
                              requests.onEntriesOf(
                                  operation, file.file().path(), file.file().document()))))
              .toList();
      Runnable then =
          wanted.option() ? () -> changePreferences(document(), wanted, true) : () -> {};
      if (!parts.isEmpty()) {
        changes.submitFiles(operation.name(), parts, then);
      } else if (!isDryRun()) {
        then.run();
      }
    });
  }

  /** Nothing is written at all if the preferences would not be valid with the new word. */
  private boolean refused(PreferencesDocument document, Wanted wanted) {
    if (document.apply(renaming(document, wanted)) instanceof PreferencesEdit.Refused refused) {
      sayFailed(Phrases.text(refused.reason(), messages));
      return true;
    }
    return false;
  }

  private static List<PreferencesChange> renaming(PreferencesDocument document, Wanted wanted) {
    return KeywordChanges.renaming(document, wanted.word(), wanted.into());
  }

  /**
   * @param again whether to change the other document if the file has changed meanwhile
   */
  private void changePreferences(PreferencesDocument seen, Wanted wanted, boolean again) {
    session.edit(
        seen,
        renaming(seen, wanted),
        outcome -> {
          switch (outcome) {
            case EditOutcome.Written _ -> {}
            case EditOutcome.Outdated(PreferencesDocument now) when again ->
                changePreferences(now, wanted, false);
            case EditOutcome.Outdated _ -> sayHalf(Phrase.of(Phrase.Kind.CHANGED_MEANWHILE));
            case EditOutcome.Refused(Phrase reason, _) -> sayHalf(reason);
            case EditOutcome.Failed(Phrase reason) -> sayHalf(reason);
          }
        });
  }

  private void sayHalf(Phrase reason) {
    sayFailed(
        messages.text("upkeep.keyword.preferences-failed.text", Phrases.text(reason, messages)));
  }

  private void sayFailed(String text) {
    changes.say(
        Banner.Tone.UNCONFIRMED,
        messages.text("upkeep.keyword.preferences-failed.title"),
        text,
        Concern.ofFile("rename-keyword"));
  }
}
