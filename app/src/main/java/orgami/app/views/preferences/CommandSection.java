package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.FlowPane;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.engine.preferences.PreferencePath;

/** Buttons for commands of the main window that belong to what a page is about. */
final class CommandSection implements Section {
  /**
   * The commands that a whole page is about. It shows no key of the file, and the search finds it
   * all the same: by the title of the page, the sentence of the section, and the extra words that
   * the bundles have at the title and {@code .words}.
   */
  record Offered(List<CommandId> commands) implements Part {
    Offered {
      commands = List.copyOf(commands);
    }

    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return of(context, commands);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return Stream.empty();
    }

    @Override
    public Optional<Entry> offer(Page page, Block block) {
      return Optional.of(
          new Entry("", Optional.empty(), page.titleKey(), block.introKey(page), List.of(), false));
    }
  }

  private final List<Button> buttons;
  private final FlowPane pane = new FlowPane();

  private CommandSection(List<Command> commands, Consumer<CommandId> run) {
    buttons = commands.stream().map(command -> button(command, run)).toList();
    pane.getStyleClass().add("preference-commands");
    pane.getChildren().setAll(buttons);
  }

  /** Makes the buttons. Each closes the window first: its command asks in the main one. */
  static CommandSection of(Context context, List<CommandId> commands) {
    return new CommandSection(
        commands.stream().map(context.command()).toList(), context.leaveFor());
  }

  private static Button button(Command command, Consumer<CommandId> run) {
    Button button = new Button(command.title());
    button.disableProperty().bind(command.disabled());
    button.visibleProperty().bind(command.present());
    button.managedProperty().bind(button.visibleProperty());
    button.setOnAction(_ -> run.accept(command.id()));
    return button;
  }

  @Override
  public Node node() {
    return pane;
  }

  @Override
  public void refresh() {}

  @Override
  public Optional<Spot> spot(Setting setting) {
    return setting.isKeyless() ? Optional.of(new Spot(pane, buttons.getFirst())) : Optional.empty();
  }

  @Override
  public void close() {
    for (Button button : buttons) {
      button.disableProperty().unbind();
      button.visibleProperty().unbind();
    }
  }
}
