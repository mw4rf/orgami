package orgami.engine.index;

import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import orgami.engine.preferences.IdPreferences;
import orgami.engine.preferences.IdPreferences.LetterCase;
import orgami.orgcore.text.OrgCharacters;

/**
 * Makes identifiers that nothing in a workspace has, nor any that this object made before. For one
 * thread.
 */
public final class NewIdentifiers implements Supplier<String> {
  /** Two of them alike are a defect of the source, not chance. */
  private static final int ATTEMPTS = 100;

  private final Supplier<UUID> source;
  private final LetterCase letterCase;
  private final Set<String> used = new HashSet<>();

  /**
   * @param source {@code UUID::randomUUID}, or a fixed one for tests
   */
  public NewIdentifiers(Supplier<UUID> source, IdPreferences preferences, WorkspaceIndex index) {
    this.source = Objects.requireNonNull(source);
    this.letterCase = preferences.letterCase();
    index
        .files()
        .forEach(file -> file.ids().keySet().forEach(id -> used.add(OrgCharacters.foldCase(id))));
  }

  /**
   * Returns a new identifier, in the letter case of the preferences.
   *
   * @throws IllegalStateException if the source only gives identifiers that are used
   */
  @Override
  public String get() {
    for (int i = 0; i < ATTEMPTS; i++) {
      // In lower case, as UUID.toString is.
      String id = source.get().toString();
      if (used.add(id)) {
        return letterCase == LetterCase.UPPER ? id.toUpperCase(Locale.ROOT) : id;
      }
    }
    throw new IllegalStateException("the source of identifiers repeats itself");
  }
}
