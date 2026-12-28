package orgami.orgcore.timestamp;

/** Two dates joined by two dashes. Org takes the kind of the first one for both. */
public record DateRange(DateStamp start, DateStamp end) implements OrgTimestamp {
  @Override
  public boolean active() {
    return start.active();
  }

  @Override
  public String format() {
    return start.format() + "--" + end.format();
  }
}
