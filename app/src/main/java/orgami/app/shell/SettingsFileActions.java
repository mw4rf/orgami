package orgami.app.shell;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.util.Duration;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.platform.FileOpener;
import orgami.app.platform.FileSaver;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Keeper;
import orgami.app.session.Session;
import orgami.app.session.SettingsLook;
import orgami.app.session.SettingsOutcome;
import orgami.app.views.preferences.SettingTitles;
import orgami.app.views.settings.ImportReview;
import orgami.app.views.settings.RefusalSheet;
import orgami.app.views.settings.SettingsTexts;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsChange;
import orgami.engine.settings.file.SettingsPart;

/**
 * All the settings in one file: written to one, imported from one once the user has seen what
 * changes, and put back as they were before the last import. None of it needs a folder that is
 * open. Used on the JavaFX Application Thread.
 */
final class SettingsFileActions {
  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final FolderChooser folders;
  private final Supplier<Optional<Keeper>> keeper;
  private final Supplier<Place> place;
  private final SettingsTexts texts;
  private final Label status = new Label();
  private final PauseTransition said = new PauseTransition(Duration.seconds(10));
  private final BooleanProperty running = new SimpleBooleanProperty();

  /** When the settings were kept that would come back; empty if there are none. */
  private final ObjectProperty<Optional<Instant>> former =
      new SimpleObjectProperty<>(Optional.empty());

  private FileSaver saver = (_, _, _, _) -> {};
  private FileOpener opener = (_, _, _) -> {};

  /**
   * @param folders asks where a folder is on this computer
   * @param keeper that of the window, if there is one when it is asked for
   * @param place where the item in the menu bar is on this system
   */
  SettingsFileActions(
      MainWindow window,
      Session session,
      Messages messages,
      FolderChooser folders,
      Supplier<Optional<Keeper>> keeper,
      Supplier<Place> place) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.folders = folders;
    this.keeper = keeper;
    this.place = place;
    this.texts = new SettingsTexts(messages, session.clock().getZone());
    status.getStyleClass().add("settings-status");
    status.setMinWidth(0);
    status.visibleProperty().bind(status.textProperty().isNotEmpty());
    status.managedProperty().bind(status.visibleProperty());
    said.setOnFinished(_ -> status.setText(""));
    window.addStatus(status);

    String busy = messages.text("palette.reason.settings");
    String asked = messages.text("palette.reason.sheet");
    var free = running.not().and(Bindings.not(window.sheets().openProperty()));
    window.commands().on(CommandId.EXPORT_SETTINGS, this::export, running.not(), busy);
    window.commands().on(CommandId.IMPORT_SETTINGS, this::choose, free, asked);
    window
        .commands()
        .presentWhile(
            CommandId.RESTORE_SETTINGS,
            Bindings.createBooleanBinding(() -> former.get().isPresent(), former));
    window.commands().on(CommandId.RESTORE_SETTINGS, this::askToRestore, free, asked);
    findFormer();
  }

  /** Sets what asks where the settings go. Until then nothing asks, and nothing is exported. */
  void setFileSaver(FileSaver value) {
    saver = value;
  }

  /** Sets what asks for the file of an import. Until then nothing asks. */
  void setFileOpener(FileOpener value) {
    opener = value;
  }

  private void findFormer() {
    session.formerSettings(former::set);
  }

  // --- Export --------------------------------------------------------------------

  private void export() {
    clear();
    saver.choose(
        window.stage(),
        messages.text("settings.save"),
        messages.text("settings.file"),
        chosen -> {
          running.set(true);
          session.exportSettings(
              chosen.file(),
              chosen.replaces(),
              keeper.get(),
              outcome -> exported(outcome, chosen.file()));
        });
  }

  private void exported(SettingsOutcome outcome, Path file) {
    running.set(false);
    String text = texts.exported(outcome, file);
    say(text);
    if (outcome instanceof SettingsOutcome.Exported done) {
      String leftOut = texts.leftOut(done);
      if (!leftOut.isEmpty()) {
        show(Banner.Tone.WARNING, messages.text("settings.left-out"), leftOut, List.of());
      }
    } else {
      show(Banner.Tone.REFUSAL, text, texts.exportHelp(outcome, file), remedy(outcome));
    }
  }

  /** What leads to the preferences if it is their errors that forbid something. */
  private List<Banner.Action> remedy(SettingsOutcome outcome) {
    return outcome instanceof SettingsOutcome.Refused(_, var problems) && !problems.isEmpty()
        ? List.of(
            new Banner.Action(
                messages.text(CommandId.PREFERENCES.messageKey()),
                window.commands().get(CommandId.PREFERENCES)::run))
        : List.of();
  }

  // --- Import --------------------------------------------------------------------

  private void choose() {
    clear();
    opener.choose(
        window.stage(),
        messages.text("settings.open"),
        file -> {
          running.set(true);
          session.lookAtSettings(
              file,
              look -> {
                switch (look) {
                  case SettingsLook.Refused(var why, var problems) -> refuse(why, problems);
                  case SettingsLook.Readable read -> review(read);
                }
              });
        });
  }

  private void review(SettingsLook.Readable read) {
    session.planImport(
        read,
        SettingsPart.ALL,
        Map.of(),
        result -> {
          switch (result) {
            case ImportPlan.Refused why -> refuse(why.phrase(), why.problems());
            case ImportPlan.Planned(ImportPlan plan) -> {
              running.set(false);
              review(read, plan);
            }
          }
        });
  }

  private void review(SettingsLook.Readable read, ImportPlan first) {
    SettingTitles titles = new SettingTitles(messages, place.get(), OperatingSystem.current());
    ImportReview[] sheet = new ImportReview[1];
    sheet[0] =
        new ImportReview(
            messages,
            texts,
            first,
            new ImportReview.Host() {
              @Override
              public void plan(
                  Set<SettingsPart> choice,
                  Map<String, String> roots,
                  Consumer<ImportPlan.Result> answer) {
                session.planImport(read, choice, roots, answer);
              }

              @Override
              public void chooseFolder(String title, Consumer<Path> chosen) {
                folders.choose(window.stage(), title, Optional.empty(), chosen);
              }

              @Override
              public List<SettingTitles.Group<SettingsChange>> named(List<SettingsChange> changes) {
                return titles.group(changes, SettingsChange::key);
              }

              @Override
              public void carryOut(ImportPlan plan) {
                running.set(true);
                session.importSettings(
                    plan,
                    keeper.get(),
                    outcome -> {
                      window.sheets().close(sheet[0]);
                      replaced(outcome, false);
                    });
              }

              @Override
              public void refuse(ImportPlan.Refused why) {
                window.sheets().close(sheet[0]);
                SettingsFileActions.this.refuse(why.phrase(), why.problems());
              }

              @Override
              public void cancel() {
                window.sheets().close(sheet[0]);
              }
            });
    window.sheets().open(sheet[0]);
  }

  private void refuse(Phrase why, List<PreferenceProblem> problems) {
    running.set(false);
    Node[] sheet = new Node[1];
    sheet[0] =
        new RefusalSheet(messages, texts, why, problems, () -> window.sheets().close(sheet[0]));
    window.sheets().open(sheet[0]);
  }

  // --- The settings of before ------------------------------------------------------

  private void askToRestore() {
    clear();
    former
        .get()
        .ifPresent(kept -> {
          ConfirmSheet[] sheet = new ConfirmSheet[1];
          sheet[0] =
              new ConfirmSheet(
                  texts.restoreQuestion(kept),
                  messages.text("settings.restore.about"),
                  messages.text("settings.restore.text"),
                  messages.text("settings.restore"),
                  messages.text("settings.cancel"),
                  yes -> {
                    window.sheets().close(sheet[0]);
                    if (yes) {
                      restore();
                    }
                  });
          window.sheets().open(sheet[0]);
        });
  }

  private void restore() {
    if (running.get()) {
      return;
    }
    clear();
    running.set(true);
    session.restoreSettings(keeper.get(), outcome -> replaced(outcome, true));
  }

  private void replaced(SettingsOutcome outcome, boolean restore) {
    running.set(false);
    findFormer();
    Banner.Action undo = new Banner.Action(messages.text("settings.undo"), this::restore);
    String title = texts.imported(outcome, restore);
    switch (outcome) {
      case SettingsOutcome.Imported done ->
          // An import stays until it is closed: Undo is on it. A restore goes by itself.
          show(
              restore ? Banner.Tone.INFORMATION : Banner.Tone.WARNING,
              title,
              texts.atNextStart(done.atNextStart()),
              restore ? List.of() : List.of(undo));
      case SettingsOutcome.Failed(_, var soFar) when soFar.hasChanged() ->
          show(Banner.Tone.UNCONFIRMED, title, texts.importHelp(outcome), List.of(undo));
      default -> show(Banner.Tone.REFUSAL, title, texts.importHelp(outcome), remedy(outcome));
    }
  }

  // --- What is said ------------------------------------------------------------------

  private void clear() {
    window.banners().clear(Banner.Subject.Kind.SETTINGS_FILE);
  }

  private void show(Banner.Tone tone, String title, String text, List<Banner.Action> actions) {
    window
        .banners()
        .show(
            new Banner(
                tone, Banner.Subject.of(Banner.Subject.Kind.SETTINGS_FILE), title, text, actions));
  }

  private void say(String text) {
    status.setText(text);
    said.playFromStart();
  }
}
