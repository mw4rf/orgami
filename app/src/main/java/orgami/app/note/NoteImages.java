package orgami.app.note;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.scene.image.Image;
import orgami.app.editor.LinePicture;
import orgami.app.editor.org.LineImage;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFiles;
import orgami.app.links.LinkedFiles.Place;
import orgami.app.note.ImageFile.Size;
import orgami.app.work.Background;
import orgami.engine.links.ImageLink;
import orgami.engine.links.ImageLink.Width;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The images of the text that is open in the editor. The files are looked for, read and decoded in
 * the background, one after the other and only those that are asked for, which are the visible
 * ones; meanwhile a line of text is in their place. Used on the JavaFX Application Thread.
 */
final class NoteImages {
  private static final Log LOG = Log.of(NoteImages.class);

  /** Of those that are asked for, the last ones: the others are not visible any more. */
  private static final int MAX_WAITING = 100;

  /** The pixels that are kept for the images that are not visible. */
  private static final long MAX_KEPT = 40_000_000;

  private final Messages messages;
  private final Runnable changed;
  private final Background.Slot slot;
  private final Path home;

  private Passage passage;
  private LinkedFiles files;

  /** How wide an image is whose link does not say; nothing for its own width. */
  private Optional<Width> usual = Optional.empty();

  /** Of what the links name, by what they say. */
  private final Map<Named, Held> held = new HashMap<>();

  /** The last one is looked for first. */
  private final Deque<Request> waiting = new ArrayDeque<>();

  /** What is being looked for, or null. */
  private Named working;

  /** The images, the one that was used last at the end. */
  private final Map<Content, Image> kept = new LinkedHashMap<>(16, 0.75f, true);

  /** What a link says. */
  private record Named(boolean attached, String path, String properties) {}

  /**
   * What is looked for.
   *
   * @param text the width of the text
   * @param scale the pixels of the screen for each point
   */
  private record Request(Named named, Optional<Width> width, double text, double scale) {}

  /** A state of a file. */
  private record Version(Path file, long bytes, FileTime time) {}

  /** An image as it was decoded. */
  private record Content(Version version, int width) {}

  /** What was found. */
  private sealed interface Look {
    record Shown(Content content, Size size, Image image) implements Look {}

    /** The key of a message that has the path as its argument. */
    record Refused(String message) implements Look {}
  }

  private static final class Held {
    private Look look;

    /** Whether the file is to be looked at again: it may be another one. */
    private boolean stale;

    /** Whether it was shown since the images were last tidied, so probably still is. */
    private boolean used;
  }

  /**
   * @param changed runs when there is something else to show
   */
  NoteImages(Messages messages, Background background, Path home, Runnable changed) {
    this.messages = messages;
    this.changed = changed;
    this.slot = background.slot();
    this.home = home;
  }

  /** Forgets every image. */
  void clear() {
    slot.cancel();
    working = null;
    waiting.clear();
    held.clear();
    kept.clear();
    passage = null;
  }

  /** Takes what is open and where files may be; those that are shown are looked at again. */
  void follow(Passage open, List<Path> roots, Preferences preferences) {
    passage = open;
    int points = preferences.editor().imageWidth();
    usual = points == 0 ? Optional.empty() : Optional.of(new Width.Points(points));
    files = new LinkedFiles(roots, home, preferences.attach().directory());
    refresh();
  }

  /** Takes another state of the same file: the entry may have its attachments elsewhere. */
  void follow(Passage now) {
    passage = now;
    refresh();
  }

  /** Looks at the files again that are shown, but not at their content if they are the same. */
  void refresh() {
    held.values().forEach(one -> one.stale = true);
    if (!held.isEmpty()) {
      changed.run();
    }
  }

  /**
   * Returns what is shown for a link now.
   *
   * @param text the width of the text
   * @param scale the pixels of the screen for each point
   */
  LinePicture picture(LineImage line, double text, double scale) {
    ImageLink link = line.link();
    Named named = new Named(link.attached(), link.path(), line.properties());
    Optional<Width> asked = link.width().or(() -> usual);
    Request request = new Request(named, asked, text, scale);
    Held known = held.computeIfAbsent(named, _ -> new Held());
    known.used = true;
    if (known.look == null || known.stale) {
      ask(request, known);
    }
    return switch (known.look) {
      case null -> new LinePicture.Told(messages.text("note.image.loading", link.path()));
      case Look.Refused(String message) ->
          new LinePicture.Told(messages.text(message, link.path()));
      case Look.Shown shown -> {
        double width = width(asked, shown.size(), text);
        if (shown.content().width() < shown.size().decoded(width * scale)) {
          ask(request, known);
        }
        // So that it is the last one to be forgotten.
        kept.get(shown.content());
        yield new LinePicture.Drawn(
            shown.image(),
            width,
            Math.max(1, width * shown.size().height() / shown.size().width()),
            messages.text("note.image.name", name(link.path())));
      }
    };
  }

  private static String name(String path) {
    return path.substring(path.lastIndexOf('/') + 1);
  }

  private static double width(Optional<Width> asked, Size size, double text) {
    double width =
        switch (asked.orElse(null)) {
          case null -> size.width();
          case Width.Points(int count) -> count;
          case Width.Share(double part) -> part * text;
        };
    return Math.max(1, Math.min(width, text));
  }

  private void ask(Request request, Held known) {
    if (request.named().equals(working) && !known.stale) {
      return;
    }
    waiting.removeIf(other -> other.named().equals(request.named()));
    waiting.addLast(request);
    if (waiting.size() > MAX_WAITING) {
      waiting.removeFirst();
    }
    next();
  }

  private void next() {
    if (working != null || waiting.isEmpty()) {
      return;
    }
    Request request = waiting.removeLast();
    working = request.named();
    Passage of = passage;
    LinkedFiles in = files;
    Map<Content, Image> images = Map.copyOf(kept);
    Held asked = held.computeIfAbsent(request.named(), _ -> new Held());
    asked.stale = false;
    Look before = asked.look;
    slot.submit(
        () -> look(request, of, in, before, images),
        look -> found(asked, look),
        failure -> {
          // The message of an exception may hold the name of a file.
          LOG.error("An image could not be shown: {0}", LogValue.type(failure));
          found(asked, new Look.Refused("note.image.unreadable"));
        });
  }

  private void found(Held asked, Look look) {
    working = null;
    boolean same = look.equals(asked.look);
    asked.look = look;
    if (look instanceof Look.Shown shown && kept.put(shown.content(), shown.image()) == null) {
      forgetOld();
    }
    if (!same) {
      changed.run();
    }
    next();
  }

  /**
   * Leaves out the images that were used the longest ago, but none that is visible: it would be
   * read again at once, and another one would go for it.
   */
  private void forgetOld() {
    Set<Content> visible = new HashSet<>();
    for (Held one : held.values()) {
      if (one.used && one.look instanceof Look.Shown shown) {
        visible.add(shown.content());
      }
      one.used = false;
    }
    long pixels = kept.values().stream().mapToLong(NoteImages::pixels).sum();
    for (Content content : List.copyOf(kept.keySet())) {
      if (pixels <= MAX_KEPT) {
        return;
      }
      if (!visible.contains(content)) {
        pixels -= pixels(kept.remove(content));
        held.values()
            .removeIf(
                one -> one.look instanceof Look.Shown shown && shown.content().equals(content));
      }
    }
  }

  private static long pixels(Image image) {
    return (long) (image.getWidth() * image.getHeight());
  }

  // In the background

  private static Look look(
      Request request,
      Passage passage,
      LinkedFiles files,
      Look before,
      Map<Content, Image> images) {
    Named named = request.named();
    Place place =
        named.attached()
            ? files.attachment(passage.path(), passage.holder(named.properties()), named.path())
            : files.file(passage.path(), named.path());
    return switch (place) {
      case Place.Missing _ -> new Look.Refused("note.image.missing");
      case Place.Outside _ -> new Look.Refused("note.image.outside");
      case Place.Found found -> {
        try {
          yield read(found.real(), request, before, images);
        } catch (IOException | SecurityException e) {
          yield new Look.Refused("note.image.unreadable");
        }
      }
    };
  }

  private static Look read(Path file, Request request, Look before, Map<Content, Image> images)
      throws IOException {
    BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
    if (!attributes.isRegularFile()) {
      return new Look.Refused("note.image.unreadable");
    }
    if (attributes.size() > ImageFile.MAX_BYTES) {
      return new Look.Refused("note.image.too-large");
    }
    Size size = ImageFile.size(file);
    if (size.isTooLarge()) {
      return new Look.Refused("note.image.too-large");
    }
    double shown = width(request.width(), size, request.text()) * request.scale();
    Version version = new Version(file, attributes.size(), attributes.lastModifiedTime());
    Content content = new Content(version, size.decoded(shown));
    if (before instanceof Look.Shown same
        && same.content().version().equals(version)
        && same.content().width() >= content.width()) {
      return same;
    }
    Image known = images.get(content);
    return new Look.Shown(
        content, size, known != null ? known : ImageFile.decode(file, content.width()));
  }
}
