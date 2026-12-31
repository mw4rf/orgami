package orgami.app.editor.org;

import java.util.ArrayList;
import java.util.List;

/**
 * The style classes of Org text in the editor. The names are stable: a stylesheet of the user may
 * use them (plan/UI.md §9). Their appearance is in {@code editor.css}.
 */
final class OrgStyles {
  // Of a whole line

  static final String HEADLINE = "org-headline";
  static final String HEADLINE_DONE = "org-headline-done";

  /** Every line of a block, those that open and close it included. */
  static final String BLOCK_LINE = "org-block-line";

  /** The levels have the classes {@code org-level-1} to {@code org-level-8}, then again from 1. */
  private static final int LEVELS = 8;

  private static final String LEVEL = "org-level-";

  /** Of every headline, if the levels are to have one colour. */
  private static final String LEVEL_PLAIN = "org-level-plain";

  // Of a part of a line

  static final String STARS = "org-stars";

  /** Those before the last one, if they are not to be seen. */
  static final String STARS_HIDDEN = "org-stars-hidden";

  static final String TODO = "org-todo";
  static final String DONE = "org-done";
  static final String PRIORITY = "org-priority";
  static final String COMMENT_KEYWORD = "org-comment-keyword";
  static final String TAGS = "org-tags";
  static final String PLANNING = "org-planning";
  static final String TIMESTAMP = "org-timestamp";
  static final String ACTIVE = "org-timestamp-active";
  static final String INACTIVE = "org-timestamp-inactive";
  static final String CLOCK = "org-clock";
  static final String DRAWER = "org-drawer";
  static final String PROPERTY_KEY = "org-property-key";
  static final String PROPERTY_VALUE = "org-property-value";
  static final String BLOCK_MARK = "org-block-mark";
  static final String BLOCK_PARAMETERS = "org-block-parameters";

  /** The contents of a block that are not Org text. */
  static final String BLOCK = "org-block";

  static final String LINK = "org-link";
  static final String LINK_TARGET = "org-link-target";
  static final String BOLD = "org-bold";
  static final String ITALIC = "org-italic";
  static final String UNDERLINE = "org-underline";
  static final String STRIKE_THROUGH = "org-strike-through";
  static final String VERBATIM = "org-verbatim";
  static final String CODE = "org-code";

  /** The characters around an emphasis, and the {@code ::} after a term. */
  static final String MARKUP = "org-markup";

  static final String BULLET = "org-bullet";
  static final String COUNTER = "org-counter";
  static final String CHECKBOX = "org-checkbox";
  static final String CHECKBOX_CHECKED = "org-checkbox-checked";
  static final String TERM = "org-term";
  static final String COOKIE = "org-cookie";
  static final String TABLE = "org-table";
  static final String TABLE_LINE = "org-table-line";
  static final String COMMENT = "org-comment";
  static final String FIXED_WIDTH = "org-fixed-width";
  static final String RULE = "org-rule";
  static final String META_KEY = "org-meta-key";
  static final String META_VALUE = "org-meta-value";
  static final String FOOTNOTE = "org-footnote";
  static final String TARGET = "org-target";
  static final String ENTITY = "org-entity";
  static final String MACRO = "org-macro";

  // Of a part of a source block, beside org-block

  static final String CODE_KEYWORD = "code-keyword";
  static final String CODE_STRING = "code-string";
  static final String CODE_COMMENT = "code-comment";
  static final String CODE_NUMBER = "code-number";

  private OrgStyles() {}

  /**
   * @param faded whether it is shown as that of a finished task
   * @param colored whether its level has its own colour
   */
  static List<String> headline(int level, boolean faded, boolean colored) {
    List<String> classes = new ArrayList<>();
    classes.add(HEADLINE);
    classes.add(LEVEL + ((level - 1) % LEVELS + 1));
    if (!colored) {
      classes.add(LEVEL_PLAIN);
    }
    if (faded) {
      classes.add(HEADLINE_DONE);
    }
    return List.copyOf(classes);
  }
}
