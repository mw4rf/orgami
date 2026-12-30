package orgami.engine.operations;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.index.WrittenPath;
import orgami.engine.settings.OrgFile;

/**
 * Where an entry is archived, as {@code org-archive--compute-location} reads it: a file, {@code ::}
 * and a heading, either of which may be empty. {@code %s} is the name of the file archived from, in
 * both (oracle {@code archive-location-*}).
 *
 * @param file absolute
 * @param heading the whole headline under which it goes, stars included; empty for the end of the
 *     file or of the day. In a date tree its stars are those it has under a day.
 * @param dateTree whether it goes under a day of a date tree
 */
record ArchiveLocation(Path file, Optional<String> heading, boolean dateTree) {
  private static final String PROPERTY = "ARCHIVE";
  private static final String SEPARATOR = "::";
  private static final Pattern DATE_TREE = Pattern.compile("datetree/(\\**)(.*)");
  private static final String DAY_STARS = "***";
  private static final Pattern HEADLINE = Pattern.compile("\\*+ .*[^ \\t]");
  private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

  /**
   * Returns the location that an entry has: that of the nearest property {@code ARCHIVE}, else that
   * of the file, else that of the preferences (oracle {@code archive-location-property}, {@code
   * archive-location-keyword}).
   */
  static Optional<ArchiveLocation> of(OrgFile file, int entry, Path home) {
    String text =
        FileOutline.of(file)
            .entries()
            .get(entry)
            .inheritedProperty(PROPERTY)
            .map(PropertyValue::text)
            .orElse(file.settings().archiveLocation());
    return of(text, file.path(), home);
  }

  /**
   * Reads a location. Nothing if it has no {@code ::} (oracle {@code archive-location-invalid}), or
   * a form that no case shows: another directive than one {@code %s}, the home of another user, a
   * directory, a name that no file of this system can have, a heading that would not be a headline.
   *
   * @param source the file archived from, absolute
   */
  static Optional<ArchiveLocation> of(String location, Path source, Path home) {
    int at = location.indexOf(SEPARATOR);
    if (at < 0 || CONTROL.matcher(location).find()) {
      return Optional.empty();
    }
    String fileName = source.getFileName().toString();
    Optional<Path> file =
        formatted(location.substring(0, at), fileName).flatMap(name -> path(name, source, home));
    Optional<String> heading = formatted(location.substring(at + SEPARATOR.length()), fileName);
    return file.isEmpty() || heading.isEmpty()
        ? Optional.empty()
        : withHeading(file.get(), heading.get());
  }

  private static Optional<ArchiveLocation> withHeading(Path file, String text) {
    Matcher tree = DATE_TREE.matcher(text);
    boolean dateTree = tree.matches();
    String heading = dateTree ? DAY_STARS + tree.group(1) + tree.group(2) : text;
    if (dateTree ? tree.group(1).isEmpty() : !text.startsWith("*")) {
      // Oracle archive-location-heading-without-star.
      return Optional.of(new ArchiveLocation(file, Optional.empty(), dateTree));
    }
    boolean known = HEADLINE.matcher(heading).matches();
    return known && (!dateTree || tree.group(1).length() == 1)
        ? Optional.of(new ArchiveLocation(file, Optional.of(heading), dateTree))
        : Optional.empty();
  }

  private static Optional<Path> path(String written, Path source, Path home) {
    String name = WrittenPath.read(written, source);
    if (name.isBlank()) {
      return Optional.of(source.normalize());
    }
    if (name.endsWith("/")) {
      return Optional.empty();
    }
    if (name.startsWith("~") && !name.startsWith("~/")) {
      return Optional.empty();
    }
    try {
      Path file =
          name.startsWith("~/") ? home.resolve(name.substring(2)) : source.resolveSibling(name);
      // On Windows, "D:x" is in whatever directory is the current one of another drive.
      return Optional.of(file.normalize())
          .filter(path -> path.isAbsolute() || path.getRoot() == null);
    } catch (InvalidPathException e) {
      // On Windows, a colon or a star for example.
      return Optional.empty();
    }
  }

  /** Does what {@code format} does with one argument. */
  private static Optional<String> formatted(String text, String fileName) {
    StringBuilder result = new StringBuilder();
    boolean used = false;
    for (int at = 0; at < text.length(); at++) {
      char c = text.charAt(at);
      if (c != '%') {
        result.append(c);
        continue;
      }
      at++;
      char directive = at < text.length() ? text.charAt(at) : ' ';
      if (directive == '%') {
        result.append('%');
      } else if (directive == 's' && !used) {
        result.append(fileName);
        used = true;
      } else {
        return Optional.empty();
      }
    }
    return Optional.of(result.toString());
  }

  boolean isIn(Path source) {
    return file.equals(source.normalize());
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "ArchiveLocation[heading=" + heading.isPresent() + ", dateTree=" + dateTree + "]";
  }
}
