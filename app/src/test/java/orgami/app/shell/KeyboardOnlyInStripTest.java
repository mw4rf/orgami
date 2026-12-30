package orgami.app.shell;

import orgami.app.command.CommandId;

/** The same without a pointer in a narrow column, where a drawer takes the whole width. */
class KeyboardOnlyInStripTest extends KeyboardOnlyTest {
  @Override
  String settings() {
    return "\n[ui]\nlayout = \"strip\"\n";
  }

  @Override
  void toSidebar() {
    palette(CommandId.TOGGLE_SIDEBAR);
    tabTo("sidebar-list");
  }

  @Override
  String afterChoice() {
    return "agenda-list";
  }
}
