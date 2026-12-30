package orgami.engine.links;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import orgami.orgcore.text.Span;

/**
 * A link that is shown as an image (oracle {@code attachments/}). Whether there is such a file is
 * not known here.
 *
 * @param span the whole link, with its description if it has one
 * @param attached whether the path starts from the folder of the attachments of the entry, and not
 *     from that of the file
 * @param path as the link gives it, without its type and without an option after {@code ::}
 * @param width what {@code #+ATTR_ORG: :width} asks for
 */
public record ImageLink(Span span, boolean attached, String path, Optional<Width> width) {
  private static final Set<String> EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif");

  public ImageLink {
    Objects.requireNonNull(span);
    Objects.requireNonNull(path);
    Objects.requireNonNull(width);
  }

  /** How wide an image is shown. */
  public sealed interface Width {
    /** As many points. */
    record Points(int count) implements Width {}

    /** A part of the width of the text, 1 for the whole. */
    record Share(double part) implements Width {}
  }

  /** Whether a path has the name of an image that orgami can show. */
  public static boolean isImage(String path) {
    return EXTENSIONS.contains(path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ImageLink[span=" + span + ", attached=" + attached + "]";
  }
}
