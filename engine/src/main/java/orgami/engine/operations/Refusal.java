package orgami.engine.operations;

import java.util.Locale;
import orgami.store.EntryRef;

/** Why an {@link Operation} is not possible. */
public enum Refusal {
  /** The file does not declare this keyword. */
  UNKNOWN_STATE,
  /** An entry below this one has to be done first ({@code todo.enforce_dependencies}). */
  BLOCKED_BY_CHILD,
  /** The entries are ordered, and one that comes before has to be done first. */
  BLOCKED_BY_EARLIER,
  /** A box in the entry has to be checked first ({@code todo.enforce_checkbox_dependencies}). */
  BLOCKED_BY_CHECKBOX,
  /** The entry repeats, and archiving it would complete it: see {@link SetState} for that. */
  REPEATING_ENTRY,
  /**
   * The file that receives the entry has other keywords, so that it cannot be marked done there
   * ({@code archive.mark_done}).
   */
  ARCHIVE_OTHER_KEYWORDS,
  /** A note was given and nothing records it: it would be lost. */
  NOTE_NOT_EXPECTED,
  /** A line of the note would be read as a drawer, a keyword line or half a block. */
  NOTE_READ_AS_STRUCTURE,
  /** The note has half of a character, which no file can hold. */
  NOTE_NOT_ENCODABLE,
  /**
   * With the record above it, the text of the entry would be read otherwise: a line that closes or
   * opens a drawer or a block alone would become a part of the record.
   */
  LOG_READ_DIFFERENTLY,
  /** There is a tab between the stars and the keyword, where Org wants spaces. */
  TAB_BEFORE_KEYWORD,
  /**
   * The priority cookie is in lower case, or no space follows it: Org takes it for a part of the
   * title, and would remove it with the title.
   */
  PRIORITY_IN_TITLE,
  /** The priority, or the default one that is asked for, is not in the range of the file. */
  PRIORITY_OUT_OF_RANGE,
  /** There is no priority to remove. */
  NO_PRIORITY,
  /** A tag is empty, or has a character that Org does not accept in one. */
  INVALID_TAG,
  /** Org would not read the word as a task keyword. */
  INVALID_KEYWORD,
  /** The word is a task keyword of the file already. */
  KEYWORD_EXISTS,
  /** With the new path of a file, a link would be read as something else, or hide another one. */
  LINK_READ_DIFFERENTLY,
  /** The new headline would be read as another one than the one meant. */
  HEADLINE_READ_DIFFERENTLY,
  /** A title is a part of one line. */
  TITLE_OF_SEVERAL_LINES,
  /** A new note needs a title. */
  EMPTY_TITLE,
  /** The planning line has items that Org reads in several ways. */
  UNUSUAL_PLANNING_LINE,
  /** The planning line would be read as another one than the one meant. */
  PLANNING_READ_DIFFERENTLY,
  /** The planning line holds text that the change would remove, or join to other words. */
  PLANNING_TEXT_LOST,
  /** Without the planning line, the text below it would become one. */
  TEXT_BECOMES_PLANNING,
  /** The name is empty, has white space in it, or is the one that ends a drawer. */
  INVALID_PROPERTY_NAME,
  /** The value has a line break; that of a property is a part of one line. */
  PROPERTY_VALUE_OF_SEVERAL_LINES,
  /** The value does not match the type that the preferences or the file give to the property. */
  INVALID_PROPERTY_VALUE,
  /** The line would not be read as that property, because of the format of the preferences. */
  PROPERTY_READ_DIFFERENTLY,
  /** Several lines add to the value of the property: which one is meant is not known. */
  SEVERAL_PROPERTY_LINES,
  /** The property is the state of the entry: {@link SetState}. */
  PROPERTY_IS_STATE,
  /** The property is the priority cookie of the headline. */
  PROPERTY_IS_PRIORITY,
  /** The property is the tags of the headline. */
  PROPERTY_IS_TAGS,
  /** The property is the title: {@link SetTitle}. */
  PROPERTY_IS_TITLE,
  /** The property is the date {@code SCHEDULED} of the planning line. */
  PROPERTY_IS_SCHEDULED,
  /** The property is the date {@code DEADLINE} of the planning line. */
  PROPERTY_IS_DEADLINE,
  /** Org computes the property from the entry: nothing sets it. */
  PROPERTY_IS_COMPUTED,
  /** Without the property drawer, the text below it would become one. */
  TEXT_BECOMES_PROPERTIES,
  /** The commands of Org do not find the drawer of the file where it is, and would add another. */
  UNUSUAL_PROPERTY_DRAWER,
  /** The file starts with a headline: there is no text that could have properties. */
  NO_TEXT_BEFORE_HEADLINES,
  /** The identifier is empty, has white space in it, or is the word that stands for no value. */
  INVALID_ID,
  /** Another entry of the file, or the file itself, has this identifier. */
  ID_ALREADY_USED,
  /** There are more entries without identifier than identifiers. */
  NOT_ENOUGH_IDS,
  /**
   * The change would move a carriage return that is a character of its line, or make a line ending
   * of it: the file has mixed line endings, or ends in one.
   */
  CARRIAGE_RETURN,
  /** The Java runtime does not have the day names of the language of the preferences. */
  DAY_NAMES_MISSING,
  /** The date asked for is not in the calendar, or has not four digits for the year. */
  INVALID_DATE,
  /** The time asked for is not one of a day, or the end does not come after a start. */
  INVALID_TIME,
  /** The entry has no date of the kind that is to be changed. */
  DATE_MISSING,
  /** The timestamp has no time of day, or no end, that could be moved. */
  TIME_MISSING,
  /** There is another text where the timestamp to move should be. */
  TIMESTAMP_NOT_FOUND,
  /**
   * The timestamp belongs to a clock line, a property, a keyword line, or a line that opens or
   * closes a block alone.
   */
  TIMESTAMP_NOT_MOVABLE,
  /** The timestamp has a part that Org does not read, and that the change would lose. */
  UNUSUAL_TIMESTAMP,
  /** The name of the drawer for records is not one that a drawer can have. */
  INVALID_DRAWER_NAME,
  /** The heading under which the new entry goes is not in the file. */
  TARGET_NOT_FOUND,
  /** Several headings have the titles of the target. */
  SEVERAL_TARGETS,
  /** The text of the new entry would be read as something else, such as its planning line. */
  BODY_READ_DIFFERENTLY,
  /** The heading would cut a block, a drawer or the lines under a headline in two. */
  HEADING_CUTS_TEXT,
  /** The command of Org would fail there, or write the heading at the end of a line of text. */
  NO_LINE_FOR_HEADING,
  /**
   * A statistics cookie to update is in something that this version does not read as Org does: a
   * caption, a formula, a dynamic block, half of a block.
   */
  COOKIES_IN_BODY,
  /** A line of a block looks like a checkbox: Org would count checkboxes, and not find it. */
  CHECKBOX_IN_LITERAL_TEXT,
  /** The line is no list item, or there is none under the headline. */
  NOT_AN_ITEM,
  /** The line is not the one that was designated: the text has changed since. */
  LINE_CHANGED,
  /** This change of a checkbox is made on an item, not on all those under a headline. */
  NOT_ON_HEADLINE,
  /** The entry is ordered, and a box before this one is not checked. */
  EARLIER_BOX_UNCHECKED,
  /** The commands of Org read this list in another way than its parser. */
  UNUSUAL_LIST,
  /** The file is not the one that was compared with a version: it has changed since. */
  CHANGED_SINCE_COMPARISON,
  /** The text is not the one that was edited: it has changed since. */
  BODY_CHANGED,
  /** The new text has a character that no Org file holds, or a lone carriage return. */
  INVALID_CHARACTER,
  /** A line of the new text would be a headline, and would split or leave what is edited. */
  BODY_HAS_HEADLINE,
  /** The start of the new text would become the planning line or a drawer of the entry. */
  BODY_READ_AS_METADATA,
  /** The new text opens or closes a drawer or a block without the other half. */
  BODY_UNBALANCED,
  /** The new text changes the keywords of the file, and some headline would be read otherwise. */
  BODY_CHANGES_KEYWORDS,
  /** More entries are to be removed than there are siblings of one level. */
  TOO_FEW_SIBLINGS,
  /** The file that is to be created has text already. */
  FILE_HAS_TEXT,
  /** The name of the new file does not end in {@code .org}. */
  NOT_AN_ORG_NAME,
  /** Windows, macOS and Linux do not all take the name of the new file. */
  NAME_NOT_PORTABLE,
  /** The text of the new file does not end with a newline, or there is none. */
  NO_FINAL_NEWLINE,
  /** The text of the new file has a carriage return, a mark, or half a drawer or block. */
  UNUSUAL_NEW_TEXT,
  /** The archive location has no {@code ::}, or a form that Org or this version does not read. */
  ARCHIVE_LOCATION_INVALID,
  /** The archive location names another file than when the user asked. */
  ARCHIVE_ELSEWHERE,
  /** The archive location is the entry itself, or a heading inside it. */
  ARCHIVE_INSIDE_ENTRY,
  /** The archive file has no place of the kind that is asked for. */
  ARCHIVE_PLACE,
  /**
   * The location has a heading or a date tree, where no case shows an entry that comes first
   * ({@code archive.newest_first}).
   */
  ARCHIVE_NEWEST_FIRST,
  /** The path of the archive or of the file archived from makes another file of a new archive. */
  UNUSUAL_ARCHIVE_NAME,
  /** Emacs would destroy the headline without title that is before the place. */
  EMPTY_HEADLINE_BEFORE,
  /** The file wants odd levels only. */
  ODD_LEVELS,
  /** The date tree has headlines that look like dates, or names that no case shows. */
  UNUSUAL_DATE_TREE,
  /** The level changes, and the text below the headlines would have to move with it. */
  INDENTED_TEXT,
  /** The archived entry would be read as another one than the one meant. */
  ARCHIVED_TEXT_READ_DIFFERENTLY,
  /** The entry has changed since its text was given to the archive. */
  ARCHIVED_ENTRY_CHANGED,
  /** The entry is at the first level: it cannot go up. */
  FIRST_LEVEL,
  /** There are not that many entries of the same level on that side, under the same parent. */
  NO_SIBLING_TO_PASS,
  /** The heading to go to is the entry itself or one that it contains. */
  DESTINATION_INSIDE_ENTRY,
  /** The heading to go to is no longer in the file, has changed, or could be one of several. */
  DESTINATION_NOT_FOUND,
  /** The entry, or one that it contains, is no longer the text that was copied elsewhere. */
  ENTRY_CHANGED_SINCE_COPY,
  /** One of several entries is no longer in the file. */
  ENTRY_NOT_FOUND,
  /** Several entries of the file have the identifier of one that is meant. */
  ENTRY_DUPLICATE_ID,
  /** Several entries of the file look like one that is meant. */
  ENTRY_AMBIGUOUS_PATH,
  /** An entry, or one that it contains, is no longer the text that the user saw. */
  ENTRY_CONTENT_CHANGED,
  /** The change of one of several entries changes the settings of the file for the next ones. */
  ENTRIES_CHANGE_SETTINGS,
  /** The entry has no clock line that this version takes for a running clock. */
  NO_RUNNING_CLOCK,
  /** More than one clock runs where one is to be stopped: which one is meant is not known. */
  SEVERAL_RUNNING_CLOCKS,
  /** The clock would stop before it started. */
  CLOCK_ENDS_BEFORE_START,
  /**
   * The text is to be indented again, and a line of it would lose characters, would be read as
   * something else, or has a part that Org indents in a way that this version does not follow.
   */
  UNUSUAL_INDENTATION;

  /** Returns why an entry that is not found again cannot be changed. */
  static Refusal of(EntryRef.Resolution.Failure failure) {
    return switch (failure) {
      case NOT_FOUND -> ENTRY_NOT_FOUND;
      case DUPLICATE_ID -> ENTRY_DUPLICATE_ID;
      case AMBIGUOUS_PATH -> ENTRY_AMBIGUOUS_PATH;
      case CONTENT_CHANGED -> ENTRY_CONTENT_CHANGED;
    };
  }

  /** Returns the key of the message for the user, such as {@code operation.unknown-state}. */
  public String key() {
    return "operation." + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
