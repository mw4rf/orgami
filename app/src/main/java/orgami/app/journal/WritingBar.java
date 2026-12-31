package orgami.app.journal;

import java.util.EnumMap;
import java.util.Map;
import javafx.application.Platform;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.note.OrgEditor;
import orgami.app.theme.Icon;

/**
 * The buttons of what is written most, at the top right of a page while it is written. It lies in
 * the margin above the page: nothing moves when it comes and goes. Each button is a command of the
 * text, which keeps the keyboard when one is clicked, and gets it back when one is pressed with it.
 */
final class WritingBar extends HBox {
  private static final Map<CommandId, Icon> BUTTONS =
      new EnumMap<>(
          Map.of(
              CommandId.MAKE_TASK, Icon.CHECK,
              CommandId.TOGGLE_CHECKBOX, Icon.BOX_CHECKED,
              CommandId.TOGGLE_HEADING, Icon.HEADING,
              CommandId.TOGGLE_ITEM, Icon.LIST,
              CommandId.INSERT_LINK, Icon.LINK,
              CommandId.INSERT_TIMESTAMP, Icon.SCHEDULED,
              CommandId.INSERT_TIME, Icon.CLOCK));

  private static final double BESIDE_MODE = 8;

  /** The order in the bar. */
  private static final CommandId[] ORDER = {
    CommandId.MAKE_TASK,
    CommandId.TOGGLE_CHECKBOX,
    CommandId.TOGGLE_HEADING,
    CommandId.TOGGLE_ITEM,
    CommandId.INSERT_LINK,
    CommandId.INSERT_TIMESTAMP,
    CommandId.INSERT_TIME
  };

  private final OrgEditor editor;
  private final ObservableBooleanValue writing;

  WritingBar(OrgEditor editor, Commands commands, Messages messages) {
    this.editor = editor;
    writing = editor.writing();
    getStyleClass().add("writing-bar");
    setAccessibleRole(AccessibleRole.TOOL_BAR);
    setAccessibleText(messages.text("editor.writing-bar"));
    setManaged(false);
    setVisible(false);
    for (CommandId id : ORDER) {
      getChildren().add(new Tool(commands.get(id), BUTTONS.get(id)));
    }
    // The keyboard is nowhere for a moment on its way from the text to a button.
    writing.addListener((_, _, now) -> {
      if (now) {
        setVisible(true);
      } else {
        Platform.runLater(() -> setVisible(writing.get()));
      }
    });
    editor
        .modeWidth()
        .addListener((_, _, _) -> {
          if (getParent() != null) {
            getParent().requestLayout();
          }
        });
    addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            editor.requestFocus();
          }
        });
  }

  /** Puts it at the right of the top of a page, before the mode of the keys if there is one. */
  void place(double width) {
    applyCss();
    double wide = prefWidth(-1);
    double mode = editor.modeWidth().get();
    resizeRelocate(
        Math.round(width - wide - (mode > 0 ? mode + BESIDE_MODE : 0)), 0, wide, prefHeight(-1));
  }

  private final class Tool extends Button {
    private boolean clicked;

    Tool(Command command, Icon icon) {
      super(command.title(), icon.node());
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      // Else it is that of the text, which is not shown and has not the same height each time.
      setMinHeight(USE_PREF_SIZE);
      getStyleClass().add("icon-button");
      setAccessibleText(command.title());
      setTooltip(new Tooltip(command.description()));
      setOnAction(_ -> {
        // The commands of the text are there while it has the keyboard only.
        editor.requestFocus();
        command.run();
      });
      addEventFilter(MouseEvent.MOUSE_PRESSED, _ -> clicked = true);
      addEventFilter(MouseEvent.MOUSE_RELEASED, _ -> clicked = false);
    }

    /** A click leaves the keyboard to the text, whose caret says where the command works. */
    @Override
    public void requestFocus() {
      if (!clicked) {
        super.requestFocus();
      }
    }
  }
}
