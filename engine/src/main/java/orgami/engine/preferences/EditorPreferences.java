package orgami.engine.preferences;

/**
 * Section {@code editor}.
 *
 * @param inlineImages whether the images that a text links to are shown when it is opened
 * @param wrap whether long lines go on below; otherwise the text scrolls sideways
 * @param saveOnFocusLoss whether the text is saved when another window takes the keyboard. To leave
 *     the note saves it whatever this says
 * @param imageWidth the width of the images whose link says none, in points; 0 for their own
 * @param foldDrawers whether the drawers are folded when a text is opened
 * @param foldBlocks whether the blocks are folded when a text is opened
 * @param continueLists whether Enter begins the next item in a list
 * @param tabIndentsLists whether Tab moves an item with its children in a list
 * @param returnFollowsLink whether Enter on a link goes where it leads
 * @param clickFollowsLink whether a click on a link goes where it leads
 * @param clickChecksBoxes whether a click on a box checks it
 * @param pasteAddressAsLink whether an address that is pasted over words makes them a link
 * @param tabWrites what Tab writes where it does nothing else
 * @param caret its shape, but in the key map of Vim, whose modes have their own
 * @param highlightCode whether the code of source blocks is coloured
 * @param fadeDoneHeadlines whether the headlines of finished tasks are fainter
 * @param levelColors whether each level of headlines has its colour
 * @param searchCase of the search of the Emacs and Vim key maps
 * @param killsToClipboard whether what the Emacs and Vim key maps take is on the clipboard too
 * @param textWidth how many characters wide the text is at most, in the middle; 0 for all the width
 * @param highlightCurrentLine whether the line of the caret has another background
 * @param lineNumbers the numbers beside the lines
 * @param autoPair whether an opening bracket or quotation mark brings the closing one
 * @param hideLeadingStars whether only the last star of a headline is seen
 * @param enterOnEmptyItem what Enter does in an item without text, if it continues lists
 * @param autosaveSeconds how long after the last change the text is saved; 0 for never
 */
public record EditorPreferences(
    Keymap keymap,
    InlineImages inlineImages,
    boolean wrap,
    boolean saveOnFocusLoss,
    int imageWidth,
    boolean foldDrawers,
    boolean foldBlocks,
    boolean continueLists,
    boolean tabIndentsLists,
    boolean returnFollowsLink,
    boolean clickFollowsLink,
    boolean clickChecksBoxes,
    boolean pasteAddressAsLink,
    TabWrites tabWrites,
    boolean caretBlink,
    Caret caret,
    boolean highlightCode,
    boolean fadeDoneHeadlines,
    boolean levelColors,
    SearchCase searchCase,
    boolean killsToClipboard,
    int textWidth,
    boolean highlightCurrentLine,
    LineNumbers lineNumbers,
    boolean autoPair,
    boolean hideLeadingStars,
    EmptyItem enterOnEmptyItem,
    int autosaveSeconds) {
  public static final EditorPreferences DEFAULTS =
      new EditorPreferences(
          Keymap.MACOS,
          InlineImages.FILE,
          true,
          true,
          0,
          true,
          false,
          true,
          true,
          false,
          false,
          true,
          true,
          TabWrites.TAB,
          true,
          Caret.BAR,
          true,
          true,
          true,
          SearchCase.SMART,
          true,
          0,
          false,
          LineNumbers.OFF,
          false,
          false,
          EmptyItem.NEWLINE,
          0);

  /** The key bindings of the note editor (DEC-032). */
  public enum Keymap implements PreferenceWord {
    MACOS("macos"),
    EMACS("emacs"),
    VIM("vim");

    private final String word;

    Keymap(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** When images are shown at first; a command shows and hides them later. */
  public enum InlineImages implements PreferenceWord {
    /** As {@code #+STARTUP:} says, and hidden if it says nothing. */
    FILE("file"),
    ALWAYS("always"),
    NEVER("never");

    private final String word;

    InlineImages(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What Tab writes in the text. */
  public enum TabWrites implements PreferenceWord {
    TAB("tab"),
    /** Up to the next multiple of eight columns. */
    SPACES("spaces");

    private final String word;

    TabWrites(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The shape of the caret. */
  public enum Caret implements PreferenceWord {
    BAR("bar"),
    /** Over the next character. */
    BLOCK("block");

    private final String word;

    Caret(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Whether the case of the letters counts in a search. */
  public enum SearchCase implements PreferenceWord {
    /** Only if the text that is searched has a capital letter. */
    SMART("smart"),
    IGNORE("ignore"),
    EXACT("exact");

    private final String word;

    SearchCase(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The numbers beside the lines, which are those of the file. */
  public enum LineNumbers implements PreferenceWord {
    OFF("off"),
    ABSOLUTE("absolute"),
    /** How far each line is from that of the caret, which has its own number. */
    RELATIVE("relative");

    private final String word;

    LineNumbers(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What Enter does in an item of a list that has no text. */
  public enum EmptyItem implements PreferenceWord {
    NEWLINE("newline"),
    /** The item goes out one level, and at the first one the list ends. */
    END_LIST("end-list");

    private final String word;

    EmptyItem(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
