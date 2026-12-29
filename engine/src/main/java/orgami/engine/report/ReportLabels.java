package orgami.engine.report;

/**
 * The words of a report that is copied or exported, in the language of the interface.
 *
 * @param group header of the names of the groups
 * @param sum header of the sums, for instance the label of the property
 * @param minutes header of the sums in minutes, which only durations in {@link ReportCsv} have
 * @param entries header of the numbers of entries
 * @param invalid header of the numbers of values that do not match the type
 * @param total name of the last line
 * @param missing name of the group of the entries that have no day, no tag, no value…
 */
public record ReportLabels(
    String group,
    String sum,
    String minutes,
    String entries,
    String invalid,
    String total,
    String missing) {}
