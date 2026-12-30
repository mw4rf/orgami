package orgami.app.shell;

import orgami.app.command.CommandId;

/** The same without a pointer when the sidebar and the inspector come over the page. */
class KeyboardOnlyInFocusTest extends KeyboardOnlyTest {
  @Override
  String settings() {
    return "\n[ui]\nlayout = \"focus\"\n";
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
