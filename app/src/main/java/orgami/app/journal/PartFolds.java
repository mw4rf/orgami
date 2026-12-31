package orgami.app.journal;

import java.util.HashSet;
import java.util.Set;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;

/**
 * Which parts of a day are folded, wherever a day is listed with parts that fold. Used on the
 * JavaFX Application Thread.
 */
final class PartFolds {
  /** What is said to be folded of a part of a day that is not today, where it is another thing. */
  private static final String PAST = "/past";

  /** The parts that the user has folded, or unfolded if they are folded at first. */
  private final ReadOnlyObjectWrapper<Set<String>> toggled;

  /**
   * @param kept what {@link #toggledProperty} had
   */
  PartFolds(Set<String> kept) {
    toggled = new ReadOnlyObjectWrapper<>(this, "toggled", Set.copyOf(kept));
  }

  /** The parts that the user has folded, or unfolded if they are folded at first: to be kept. */
  ReadOnlyObjectProperty<Set<String>> toggledProperty() {
    return toggled.getReadOnlyProperty();
  }

  /**
   * @param past whether the day is before today
   */
  boolean isOpen(Part part, boolean past) {
    return toggled.get().contains(key(part, past)) == isFoldedAtFirst(part, past);
  }

  /** Folds a part, or unfolds it. */
  void toggle(Part part, boolean past) {
    Set<String> all = new HashSet<>(toggled.get());
    String key = key(part, past);
    if (!all.remove(key)) {
      all.add(key);
    }
    toggled.set(Set.copyOf(all));
  }

  /** What was done stays out of the way of what is to do; a past day has nothing else. */
  private static boolean isFoldedAtFirst(Part part, boolean past) {
    return part == NamedPart.DONE && !past;
  }

  /** What is kept of the parts of a past day is about them only. */
  private static String key(Part part, boolean past) {
    return part == NamedPart.DONE && past ? part.word() + PAST : part.word();
  }
}
