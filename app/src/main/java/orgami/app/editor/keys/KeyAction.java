package orgami.app.editor.keys;

import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;

/**
 * A command of a profile. Its key is always the profile's, also when there is nothing to do: the
 * same key never does something in the text at one time and in the window at another.
 */
record KeyAction(String id, Runnable command) implements EditorAction {
  @Override
  public boolean perform(EditorControl editor) {
    command.run();
    return true;
  }
}
