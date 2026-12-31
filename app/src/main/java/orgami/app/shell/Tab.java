package orgami.app.shell;

import java.util.List;
import java.util.stream.Stream;
import orgami.app.command.CommandId;
import orgami.engine.preferences.InterfacePreferences;

/** A tab of the journal layout. Each is a command, which the bar, the menu and the palette have. */
enum Tab {
  JOURNAL(CommandId.SHOW_JOURNAL),
  AGENDA(CommandId.SHOW_AGENDA),
  WIKI(CommandId.SHOW_WIKI);

  /** Those of all the tabs, in their order. */
  static final List<CommandId> COMMANDS = Stream.of(values()).map(Tab::command).toList();

  private final CommandId command;

  Tab(CommandId command) {
    this.command = command;
  }

  static Tab of(InterfacePreferences.Tab tab) {
    return switch (tab) {
      case JOURNAL -> JOURNAL;
      case AGENDA -> AGENDA;
      case WIKI -> WIKI;
    };
  }

  CommandId command() {
    return command;
  }
}
