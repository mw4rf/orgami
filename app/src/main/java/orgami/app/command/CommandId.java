package orgami.app.command;

import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.platform.OperatingSystem;

/**
 * Everything the application can be asked to do. The name of an action in the preferences ({@code
 * [shortcuts]}) is that of the constant in lower case, with hyphens; the key of its text is that
 * name after {@code command.}
 */
public enum CommandId {
  CAPTURE("Cmd-N"),
  CHOOSE_WORKSPACE("Cmd-O"),
  SAVE("Cmd-S"),
  SYNC(""),
  SHOW_SYNC_LOG(""),
  CHECK_CONNECTION(""),
  CREATE_REPOSITORY(""),
  EXPORT_CALENDAR(""),
  COPY_REPORT(""),
  EXPORT_REPORT(""),
  PREFERENCES("Cmd-,"),
  CLOSE_WINDOW("Cmd-W"),
  QUIT("Cmd-Q"),

  UNDO("Cmd-Z"),
  REDO("Cmd-Shift-Z"),
  SEARCH("Cmd-F"),
  SAVE_SEARCH("Cmd-Alt-F", "Cmd-Shift-F"),
  // What the search page of the journal layout shows
  SEARCH_ALL(""),
  SEARCH_AGENDA(""),
  SEARCH_TASKS(""),
  SEARCH_NOTES(""),
  SEARCH_LINKS(""),
  SEARCH_JOURNAL(""),
  PALETTE("Cmd-K"),
  RENAME_TAG(""),
  MERGE_TAG(""),
  REMOVE_TAG(""),
  RENAME_KEYWORD(""),

  OPEN_IN_EDITOR("Cmd-E"),
  MARK_DONE("Cmd-Enter"),
  MARK_DONE_STOP_REPEATING(""),
  SCHEDULE("Cmd-Shift-S"),
  DEADLINE("Cmd-Shift-D"),
  REMOVE_SCHEDULED(""),
  REMOVE_DEADLINE(""),
  MOVE_OVERDUE_TO_TODAY(""),
  CARRY_OVER_OPEN_TASKS(""),
  ADD_NOTE(""),
  CAPTURE_HERE("Cmd-Shift-N"),
  CLOCK_IN(""),
  CLOCK_OUT(""),
  CLOCK_CANCEL(""),
  TAGS("Cmd-Shift-T"),
  SET_STATE(""),
  SET_PRIORITY(""),
  SET_PROPERTY(""),
  TOGGLE_ORDERED(""),
  REFILE(""),
  REFILE_TO_FILE(""),
  ARCHIVE(""),
  TOGGLE_ARCHIVE_TAG(""),
  MOVE_UP(""),
  MOVE_DOWN(""),
  PROMOTE(""),
  DEMOTE(""),
  DELETE_ENTRY(""),

  // In the text of the note editor
  TOGGLE_CHECKBOX("Cmd-Shift-U"),
  TOGGLE_HEADING("Cmd-Shift-H"),
  CYCLE_STATE("Cmd-Shift-K"),
  MAKE_TASK(""),
  TOGGLE_ITEM(""),
  MAKE_CHECKBOX(""),
  INSERT_TIMESTAMP("Cmd-;"),
  INSERT_TIME(""),
  INSERT_DRAWER(""),
  INSERT_LINK("Cmd-L"),
  FOLLOW_LINK("Cmd-Shift-O"),
  TOGGLE_IMAGES(""),
  LINK_TO_NOTE(""),
  LINK_TO_DAY_NOTE(""),
  EDIT_DAY_PROPERTIES(""),
  NEW_NOTE(""),
  OPEN_DAILY_NOTE(""),
  ADD_TO_DAILY_NOTE(""),
  OPEN_WEEKLY_NOTE(""),
  OPEN_MONTHLY_NOTE(""),
  OPEN_YEARLY_NOTE(""),
  INSERT_PROPERTIES(""),
  INSERT_ROW(""),
  DELETE_ROW(""),
  INSERT_COLUMN(""),
  DELETE_COLUMN(""),
  INSERT_RULE(""),

  // The tabs of the journal layout
  SHOW_JOURNAL(""),
  SHOW_AGENDA(""),
  SHOW_WIKI(""),
  SHOW_DAY("Cmd-1"),
  SHOW_THREE_DAYS(""),
  SHOW_WEEK("Cmd-2"),
  SHOW_MONTH("Cmd-3"),
  SHOW_YEAR("Cmd-4"),
  SHOW_LIST("Cmd-5"),
  SHOW_DAY_NOTE("Cmd-6"),
  SHOW_LAST_LIST(""),
  GO_TO_NAME("Cmd-P"),
  GO_TO_VIEW("Cmd-Shift-G"),
  TOGGLE_CLOSED_ENTRIES(""),
  TOGGLE_ENTRIES_COLUMN(""),
  TOGGLE_SYSTEM_EVENTS(""),
  // The hours of the calendar, which has the usual keys for them itself
  ZOOM_IN(""),
  ZOOM_OUT(""),
  RESET_ZOOM(""),
  SHOW_REMINDERS(""),
  GO_TODAY("Cmd-T"),
  GO_TO_DATE(""),
  SHOW_SMALL_MONTH(""),
  TOGGLE_JOURNAL_HOURS(""),
  // The levels of the Journal
  SHOW_JOURNAL_DAY(""),
  SHOW_JOURNAL_WEEK(""),
  SHOW_JOURNAL_MONTH(""),
  SHOW_JOURNAL_YEAR(""),
  SHOW_JOURNAL_ALL(""),
  GO_BACK("Cmd-Alt-Left", "F7"),
  GO_FORWARD("Cmd-Alt-Right", "F8"),
  // Between the places that were shown. Cmd-[ and Cmd-] would take Control-[, which is Escape in
  // the keys of Vim, where Control is Cmd
  PLACE_BACK(""),
  PLACE_FORWARD(""),
  BODY_PREVIEW("Cmd-Alt-B", "Cmd-Shift-B"),
  FOLD_ALL("Cmd-Alt-Up", "Shift-F7"),
  UNFOLD_ALL("Cmd-Alt-Down", "Shift-F8"),
  FILTER_OUTLINE("Cmd-Shift-L"),
  FILTER_BY_KEYWORD(""),
  FILTER_BY_TAG(""),
  FILTER_BY_TEXT(""),
  SHOW_LINK_MAP(""),
  SHOW_DIAGNOSTICS(""),
  SHOW_LAST_CHANGE(""),
  SHOW_BACKUPS(""),
  NEW_NOTE_HERE(""),
  NEW_FOLDER(""),
  RENAME_FILE(""),
  MOVE_FILE(""),
  TRASH_FILE(""),
  REVEAL_FILE(""),
  SHOW_TRASH(""),
  PIN(""),
  UNPIN(""),
  MOVE_PIN_UP(""),
  MOVE_PIN_DOWN(""),
  ONLY_TAG(""),
  ADD_TAG(""),
  LEAVE_OUT_TAG(""),
  LAYOUT_JOURNAL(""),
  LAYOUT_PANES(""),
  LAYOUT_FOCUS(""),
  LAYOUT_PLANNER(""),
  LAYOUT_STRIP(""),
  TOGGLE_SIDEBAR("Cmd-Alt-S", "F9"),
  TOGGLE_INSPECTOR("Cmd-Alt-I", "Shift-F9"),

  MINIMIZE("Cmd-M"),
  FULL_SCREEN("Ctrl-Cmd-F", "F11"),

  COPY_DIAGNOSTICS(""),
  ABOUT("");

  private final String onMacos;
  private final String elsewhere;

  CommandId(String defaultShortcut) {
    this(defaultShortcut, defaultShortcut);
  }

  /**
   * @param elsewhere where {@code Cmd} is Control: Control with Alt is the key AltGr of many
   *     keyboards, and desktops take it with the arrows
   */
  CommandId(String onMacos, String elsewhere) {
    this.onMacos = onMacos;
    this.elsewhere = elsewhere;
  }

  /** Returns the name in the preferences, such as {@code mark-done}. */
  public String action() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Returns the key of the name shown to the user. */
  public String messageKey() {
    return "command." + action();
  }

  /** Returns the key of the name shown to the user of a system. */
  public String messageKey(OperatingSystem system) {
    return this == QUIT && system != OperatingSystem.MACOS ? "command.exit" : messageKey();
  }

  /** Returns the shortcut that applies when the preferences give none. */
  public String defaultShortcut(OperatingSystem system) {
    return system.hasCommandKey() ? onMacos : elsewhere;
  }

  /** Returns whether the command exists only while the preferences ask for it. */
  public boolean isOptional() {
    return switch (this) {
      case SYNC, SHOW_SYNC_LOG, EXPORT_CALENDAR, SHOW_REMINDERS, COPY_REPORT, EXPORT_REPORT -> true;
      case CHECK_CONNECTION, CREATE_REPOSITORY -> true;
      case TOGGLE_SYSTEM_EVENTS -> true;
      case LINK_TO_DAY_NOTE -> true;
      case LINK_TO_NOTE, NEW_NOTE, SHOW_DAY_NOTE, OPEN_DAILY_NOTE, ADD_TO_DAILY_NOTE -> true;
      default -> false;
    };
  }

  /** Returns whether the command is for something that is on or off, which its menu item shows. */
  public boolean isSwitch() {
    return switch (this) {
      case TOGGLE_IMAGES, TOGGLE_CLOSED_ENTRIES, TOGGLE_ENTRIES_COLUMN, TOGGLE_SYSTEM_EVENTS ->
          true;
      case TOGGLE_JOURNAL_HOURS -> true;
      case LAYOUT_JOURNAL, LAYOUT_PANES, LAYOUT_FOCUS, LAYOUT_PLANNER, LAYOUT_STRIP -> true;
      default -> false;
    };
  }

  /** Returns the command that a name of the preferences designates. */
  public static Optional<CommandId> of(String action) {
    return Stream.of(values()).filter(id -> id.action().equals(action)).findFirst();
  }
}
