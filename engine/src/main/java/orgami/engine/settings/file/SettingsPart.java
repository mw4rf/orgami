package orgami.engine.settings.file;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** A part of a settings file, which an import takes or leaves (plan/CONFIG.md §20). */
public enum SettingsPart {
  PREFERENCES("preferences"),
  PALETTES("palettes"),
  STYLESHEET("stylesheet"),
  PINNED("pinned"),
  ARRANGEMENT("arrangement");

  /** Every part. */
  public static final Set<SettingsPart> ALL =
      Collections.unmodifiableSet(EnumSet.allOf(SettingsPart.class));

  private final String word;

  SettingsPart(String word) {
    this.word = word;
  }

  /** Returns the word for it on the command line. */
  public String word() {
    return word;
  }

  /** Returns the part that a word of the command line means. */
  public static Optional<SettingsPart> of(String word) {
    return Stream.of(values()).filter(part -> part.word.equals(word)).findFirst();
  }

  /** Returns the parts that a file has. */
  public static Set<SettingsPart> in(SettingsFile file) {
    Set<SettingsPart> parts = EnumSet.noneOf(SettingsPart.class);
    if (file.preferences().isPresent()) {
      parts.add(PREFERENCES);
    }
    if (!file.palettes().isEmpty()) {
      parts.add(PALETTES);
    }
    if (file.stylesheet().isPresent()) {
      parts.add(STYLESHEET);
    }
    if (file.pinned().isPresent()) {
      parts.add(PINNED);
    }
    if (!file.arrangement().isEmpty()) {
      parts.add(ARRANGEMENT);
    }
    return Collections.unmodifiableSet(parts);
  }
}
