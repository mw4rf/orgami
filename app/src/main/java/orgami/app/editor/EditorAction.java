package orgami.app.editor;

import java.util.Locale;

/**
 * Something that a key or a menu item asks of the editor. The editor has those below; others can be
 * put in a {@link KeyTable} beside them, such as what Enter does in a list.
 */
public interface EditorAction {
  /** A stable name, for tests and preferences. */
  String id();

  /**
   * Does it, on the JavaFX Application Thread.
   *
   * @return false if it had no meaning here, so that the key goes to the rest of the window
   */
  boolean perform(EditorControl editor);

  /** Moves the caret; {@code extend} leaves the other end of the selection where it is. */
  record Move(Motion motion, boolean extend) implements EditorAction {
    @Override
    public String id() {
      return (extend ? "select-" : "move-") + name(motion);
    }

    @Override
    public boolean perform(EditorControl editor) {
      editor.move(motion, extend);
      return true;
    }
  }

  /** Deletes the selection, or up to where a motion goes. */
  record Delete(Motion motion) implements EditorAction {
    @Override
    public String id() {
      return "delete-" + name(motion);
    }

    @Override
    public boolean perform(EditorControl editor) {
      return editor.delete(motion);
    }
  }

  private static String name(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** The actions without a motion. */
  enum Command implements EditorAction {
    NEW_LINE {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.breakLine();
      }
    },
    TAB {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.type("\t");
      }
    },
    CUT {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.cut();
      }
    },
    COPY {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.copy();
      }
    },
    PASTE {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.paste();
      }
    },
    SELECT_ALL {
      @Override
      public boolean perform(EditorControl editor) {
        editor.selectAll();
        return true;
      }
    },
    UNDO {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.undo();
      }
    },
    REDO {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.redo();
      }
    },
    SCROLL_LINE_UP {
      @Override
      public boolean perform(EditorControl editor) {
        editor.scrollByLines(-1);
        return true;
      }
    },
    SCROLL_LINE_DOWN {
      @Override
      public boolean perform(EditorControl editor) {
        editor.scrollByLines(1);
        return true;
      }
    },
    SCROLL_PAGE_UP {
      @Override
      public boolean perform(EditorControl editor) {
        editor.scrollByPages(-1);
        return true;
      }
    },
    SCROLL_PAGE_DOWN {
      @Override
      public boolean perform(EditorControl editor) {
        editor.scrollByPages(1);
        return true;
      }
    },
    /** Leaves the editor, since Tab writes a tab. */
    FOCUS_NEXT {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.requestFocusTraversal(javafx.scene.TraversalDirection.NEXT);
      }
    },
    FOCUS_PREVIOUS {
      @Override
      public boolean perform(EditorControl editor) {
        return editor.requestFocusTraversal(javafx.scene.TraversalDirection.PREVIOUS);
      }
    };

    @Override
    public String id() {
      return EditorAction.name(this);
    }
  }
}
