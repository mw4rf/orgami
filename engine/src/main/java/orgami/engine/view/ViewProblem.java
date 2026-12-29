package orgami.engine.view;

import orgami.engine.query.QueryError;

/** Something in the definition of a block that does not apply. */
public sealed interface ViewProblem {
  /** The query is none; the positions of the error are in its text. */
  record BadQuery(QueryError error) implements ViewProblem {}

  /** The period is neither a date filter of the query language nor {@code clocked:} with dates. */
  record BadPeriod(String period) implements ViewProblem {}

  /** A sort criterion that is neither a word of {@link SortOrder} nor a declared property. */
  record UnknownSort(String criterion) implements ViewProblem {}

  /** The property to add up holds neither numbers nor durations: the block has no total. */
  record NotSummable(String property) implements ViewProblem {}
}
