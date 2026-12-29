package orgami.engine.operations;

import java.util.Locale;

/** Why an {@link Operation} is not possible. */
public enum Refusal {
  /** The file does not declare this keyword. */
  UNKNOWN_STATE,
  /** The entry repeats: its dates would have to move. */
  REPEATING_ENTRY,
  /** A note was given and nothing records it: it would be lost. */
  NOTE_NOT_EXPECTED,
  /** A line of the note would be read as a drawer, a keyword line or half a block. */
  NOTE_READ_AS_STRUCTURE,
  /** There is a tab between the stars and the keyword, where Org wants spaces. */
  TAB_BEFORE_KEYWORD,
  /**
   * The priority cookie is in lower case, or no space follows it: Org takes it for a part of the
   * title, and would remove it with the title.
   */
  PRIORITY_IN_TITLE,
  /** The new headline would be read as another one than the one meant. */
  HEADLINE_READ_DIFFERENTLY,
  /** A title is a part of one line. */
  TITLE_OF_SEVERAL_LINES,
  /** The planning line has items that Org reads in several ways. */
  UNUSUAL_PLANNING_LINE,
  /** The planning line would be read as another one than the one meant. */
  PLANNING_READ_DIFFERENTLY,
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
  /** The name of the drawer for records is not one that a drawer can have. */
  INVALID_DRAWER_NAME,
  /** The text of the entry has statistics cookies too, which this version does not update. */
  COOKIES_IN_BODY,
  /** A line of a block looks like a checkbox: Org would count checkboxes, and not find it. */
  CHECKBOX_IN_LITERAL_TEXT,
  /** More entries are to be removed than there are siblings of one level. */
  TOO_FEW_SIBLINGS,
  /** The file that is to be created has text already. */
  FILE_HAS_TEXT,
  /** The name of the new file does not end in {@code .org}. */
  NOT_AN_ORG_NAME,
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
  ARCHIVED_ENTRY_CHANGED;

  /** Returns the key of the message for the user, such as {@code operation.unknown-state}. */
  public String key() {
    return "operation." + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
