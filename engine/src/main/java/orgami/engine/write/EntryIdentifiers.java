package orgami.engine.write;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import orgami.engine.preferences.IdPreferences.LetterCase;
import orgami.engine.preferences.Preferences;
import orgami.store.EntryRef;

/**
 * Makes the identifiers that {@code ids.ensure} gives without being asked. An entry is offered the
 * same one until it has it, so that a change writes what its preview has shown.
 */
public final class EntryIdentifiers {
  /** Two of them alike are a defect of the source, not chance. */
  private static final int ATTEMPTS = 100;

  /** Previews of so many entries can be on their way at once. */
  private static final int REMEMBERED = 200;

  private record Place(Path file, EntryRef entry) {}

  private final Supplier<UUID> source;
  private final LetterCase letterCase;
  private final Predicate<String> taken;

  @SuppressWarnings("serial")
  private final Map<Place, String> offered =
      new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Place, String> eldest) {
          return size() > REMEMBERED;
        }
      };

  /**
   * @param source {@code UUID::randomUUID}, or a fixed one for tests
   * @param taken whether the workspace has an identifier already
   */
  public EntryIdentifiers(Supplier<UUID> source, Preferences preferences, Predicate<String> taken) {
    this.source = Objects.requireNonNull(source);
    this.letterCase = preferences.ids().letterCase();
    this.taken = Objects.requireNonNull(taken);
  }

  /** Returns the one for an entry that has none. */
  synchronized String of(Path file, EntryRef entry) {
    Place place = new Place(file, entry);
    String known = offered.get(place);
    if (known != null && !taken.test(known)) {
      return known;
    }
    String made = next(1).getFirst();
    offered.put(place, made);
    return made;
  }

  /**
   * Returns some that nothing has.
   *
   * @throws IllegalStateException if the source only gives identifiers that are used
   */
  synchronized List<String> next(int count) {
    Set<String> made = new HashSet<>(offered.values());
    List<String> all = new ArrayList<>();
    for (int attempts = 0; all.size() < count; attempts++) {
      String id = source.get().toString();
      String written = letterCase == LetterCase.UPPER ? id.toUpperCase(Locale.ROOT) : id;
      if (!taken.test(written) && made.add(written)) {
        all.add(written);
        attempts = 0;
      } else if (attempts > ATTEMPTS) {
        throw new IllegalStateException("the source of identifiers repeats itself");
      }
    }
    return all;
  }
}
