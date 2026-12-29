package orgami.engine.query;

/** What a text is as a query. */
public sealed interface ParsedQuery {
  record Valid(Query query) implements ParsedQuery {}

  /**
   * It is none.
   *
   * @param error the first one of the text
   */
  record Invalid(QueryError error) implements ParsedQuery {}
}
