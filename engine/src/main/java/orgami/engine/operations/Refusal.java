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
  /** The new headline would be read as another one than the one meant. */
  HEADLINE_READ_DIFFERENTLY,
  /** The planning line has items that Org reads in several ways. */
  UNUSUAL_PLANNING_LINE,
  /** The planning line would be read as another one than the one meant. */
  PLANNING_READ_DIFFERENTLY,
  /** Without the planning line, the text below it would become one. */
  TEXT_BECOMES_PLANNING,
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
  /** The text is to be indented again, and a line of it would lose characters. */
  UNUSUAL_INDENTATION;

  /** Returns the key of the message for the user, such as {@code operation.unknown-state}. */
  public String key() {
    return "operation." + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
