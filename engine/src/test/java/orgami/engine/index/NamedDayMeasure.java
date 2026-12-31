package orgami.engine.index;

/** Finds the inactive timestamps of a file again, for the measures of other packages. */
public final class NamedDayMeasure {
  private NamedDayMeasure() {}

  public static long count(FileIndex file) {
    return NamedDay.all(file.outline()).size();
  }
}
