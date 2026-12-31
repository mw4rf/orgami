package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleBooleanProperty;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.Banner;
import orgami.app.session.EditOutcome;
import orgami.app.session.Session;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;

/**
 * The commands that choose how the window is arranged. They write the preference and nothing else:
 * the window follows the file, whoever has changed it. A layout that was given at the start stays.
 */
final class LayoutActions {
  /** In the order of the menu. */
  static final List<CommandId> ALL =
      List.of(
          CommandId.LAYOUT_JOURNAL,
          CommandId.LAYOUT_PANES,
          CommandId.LAYOUT_FOCUS,
          CommandId.LAYOUT_PLANNER,
          CommandId.LAYOUT_STRIP);

  private static final PreferencePath LAYOUT = PreferencePath.of("ui", "layout");

  private final MainWindow window;
  private final Session session;
  private final Messages messages;

  LayoutActions(MainWindow window, Session session, Messages messages) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    Commands commands = window.commands();
    for (Layout layout : Layout.values()) {
      CommandId id = command(layout);
      commands.on(
          id,
          () -> choose(layout),
          Bindings.createBooleanBinding(
              () ->
                  session.documentProperty().get().isPresent()
                      && !session.stateProperty().get().hasInvalidPreferences(),
              session.documentProperty(),
              session.stateProperty()),
          messages.text("palette.reason.preferences"));
      if (session.hasGivenLayout()) {
        commands.refuseWhile(
            id, new SimpleBooleanProperty(true), messages.text("palette.reason.layout-given"));
      }
      commands.checkedWhile(
          id, Bindings.createBooleanBinding(() -> current() == layout, session.stateProperty()));
    }
  }

  private static CommandId command(Layout layout) {
    return switch (layout) {
      case JOURNAL -> CommandId.LAYOUT_JOURNAL;
      case PANES -> CommandId.LAYOUT_PANES;
      case FOCUS -> CommandId.LAYOUT_FOCUS;
      case PLANNER -> CommandId.LAYOUT_PLANNER;
      case STRIP -> CommandId.LAYOUT_STRIP;
    };
  }

  private Layout current() {
    return session.stateProperty().get().preferences().ui().layout();
  }

  private void choose(Layout layout) {
    if (layout != current()) {
      write(session.documentProperty().get().orElseThrow(), layout, true);
    }
  }

  /**
   * @param again whether to change the other document if the file has changed meanwhile
   */
  private void write(PreferencesDocument seen, Layout layout, boolean again) {
    session.edit(
        seen,
        List.of(new PreferencesChange.Set(LAYOUT, layout.word())),
        outcome -> {
          switch (outcome) {
            case EditOutcome.Written _ -> window.banners().clear(Banner.Subject.Kind.PREFERENCES);
            case EditOutcome.Outdated(PreferencesDocument now) when again ->
                write(now, layout, false);
            case EditOutcome.Outdated _ -> refuse(Phrase.of(Phrase.Kind.CHANGED_MEANWHILE));
            case EditOutcome.Refused(Phrase reason, _) -> refuse(reason);
            case EditOutcome.Failed(Phrase reason) -> refuse(reason);
          }
        });
  }

  private void refuse(Phrase reason) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.REFUSAL,
                new Banner.Subject(Banner.Subject.Kind.PREFERENCES, Optional.empty(), ""),
                messages.text("layout.not-changed"),
                Phrases.text(reason, messages),
                List.of()));
  }
}
