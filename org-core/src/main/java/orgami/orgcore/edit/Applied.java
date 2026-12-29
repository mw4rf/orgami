package orgami.orgcore.edit;

import orgami.orgcore.text.SourceText;

/**
 * The result of the edits of a plan.
 *
 * @param text the new text
 * @param positions where the places of the old text are in the new one
 */
public record Applied(SourceText text, PositionMap positions) {}
