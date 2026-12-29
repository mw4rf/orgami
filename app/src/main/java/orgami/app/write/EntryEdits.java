package orgami.app.write;

import java.util.List;
import java.util.Optional;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetTitle;

/**
 * How each field of an entry becomes an operation of the engine. A field without edit is shown and
 * cannot be changed.
 *
 * <p>This is the only place to touch when an operation arrives: give its edit in {@link
 * #AVAILABLE}.
 *
 * @param state the keyword; empty for none
 * @param title the title as Org writes it
 * @param setProperty a value for a property that the entry has or not
 * @param deleteProperty the name of a property
 * @param priority the character of the cookie; empty for none
 * @param tags all the tags of the entry itself, in order
 * @param scheduled the text of a timestamp; empty for none
 * @param deadline the text of a timestamp; empty for none
 * @param note a note for the logbook
 */
public record EntryEdits(
    Optional<Edit<Optional<String>>> state,
    Optional<Edit<String>> title,
    Optional<Edit<Property>> setProperty,
    Optional<Edit<String>> deleteProperty,
    Optional<Edit<Optional<String>>> priority,
    Optional<Edit<List<String>>> tags,
    Optional<Edit<Optional<String>>> scheduled,
    Optional<Edit<Optional<String>>> deadline,
    Optional<Edit<String>> note) {
  /** Those of which the engine has the operation. */
  public static final EntryEdits AVAILABLE =
      new EntryEdits(
          Optional.of(Change::state),
          Optional.of((entry, title) -> Change.of(entry, new SetTitle(title))),
          Optional.of((entry, property) ->
              Change.of(
                  entry, new SetProperty(PropertyHolder.ENTRY, property.key(), property.value()))),
          Optional.of(
              (entry, key) -> Change.of(entry, new DeleteProperty(PropertyHolder.ENTRY, key))),
          // Priority, tags, scheduled, deadline and note: their operations are not written yet.
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty());

  /** Makes the change that gives a field another value. */
  @FunctionalInterface
  public interface Edit<V> {
    Change change(SelectedEntry entry, V value);
  }

  /** The new value of a property. */
  public record Property(String key, String value) {
    /** Describes the sizes only. */
    @Override
    public String toString() {
      return "Property[length=" + value.length() + "]";
    }
  }
}
