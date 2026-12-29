package orgami.checks;

/**
 * A name that the user of a sample chose.
 *
 * @param kind what it names, for instance {@code tag}
 * @param position its rank among the names of its kind in the sample, from 1
 * @param sample the sample that it comes from, as a finding names it
 * @param isPublic whether a message may show the name; false for a name of the demo file
 */
record SampleName(String kind, int position, String sample, String text, boolean isPublic) {
  /** Says which name it is, and shows it only if it is public. */
  String label() {
    return kind + " " + position + " of " + sample + (isPublic ? " (" + text + ")" : "");
  }

  @Override
  public String toString() {
    return label();
  }
}
