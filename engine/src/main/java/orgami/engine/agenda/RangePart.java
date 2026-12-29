package orgami.engine.agenda;

/**
 * Which day of a range of several days a day is, which Emacs shows as {@code (2/3)}.
 *
 * @param day from 1 to {@code days}
 * @param days number of days of the range, 2 or more
 */
public record RangePart(int day, int days) {}
