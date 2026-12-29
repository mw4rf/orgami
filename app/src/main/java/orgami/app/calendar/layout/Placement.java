package orgami.app.calendar.layout;

/**
 * The rectangle of a part of an occurrence. With {@code w} the width of the day, its left edge is
 * at {@code w * column / columns} and its width is {@code w * span / columns}.
 *
 * @param from displayed start in minutes of the day, at or before the start of the part
 * @param to displayed end in minutes of the day, at or after the end of the part
 * @param column first column it covers, from 0
 * @param span number of columns it covers, 1 or more
 * @param columns number of columns of its cluster, the rectangles linked by overlaps
 */
public record Placement<K>(DayPart<K> part, int from, int to, int column, int span, int columns) {}
