package orgami.app.controls;

/** The place where a name is typed, as whoever looks at the name sees it. */
public interface Naming {
  /** Keeps the field, and says under it why the name cannot be taken. */
  void refuse(String reason);

  /** Takes the field away: the name is taken. */
  void done();
}
