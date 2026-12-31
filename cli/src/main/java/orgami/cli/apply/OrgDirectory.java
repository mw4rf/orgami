package orgami.cli.apply;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.FileIndex;
import orgami.engine.index.IdHolder;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.OtherNames;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.FileLook;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;

/**
 * The files that the command works on, read as the application reads them, and what the references
 * designate in them.
 *
 * <p>A reference is one of these:
 *
 * <ul>
 *   <li>{@code FILE:LINE}, the entry whose headline is that line, from 1;
 *   <li>{@code id:IDENTIFIER}, the only entry, or file, of the workspace that has it;
 *   <li>{@code FILE}, the file itself.
 * </ul>
 *
 * <p>A path starts at the directory of the workspace. A line that is not a headline designates
 * nothing: the entry around it is not taken for it.
 */
final class OrgDirectory {
  private static final String BY_ID = "id:";
  private static final Pattern BY_LINE = Pattern.compile("(.+):([0-9]{1,9})", Pattern.DOTALL);

  private final Path root;
  private final WorkspaceSettings settings;
  private final SettingsReader reader;
  private final Workspace workspace;
  private final WorkspaceSnapshot snapshot;
  private final Map<Path, OrgFile> files = new TreeMap<>();
  private final WorkspaceIndex index;

  /**
   * Reads every file of the directory.
   *
   * @param root a real path
   */
  OrgDirectory(Path root, Preferences preferences) {
    this.root = root;
    this.reader = new SettingsReader(preferences);
    WorkspacePreferences wanted = preferences.workspace();
    this.settings =
        new WorkspaceSettings(
            List.of(root),
            wanted.include(),
            wanted.exclude(),
            wanted.archives(),
            wanted.maxFileSizeKb() * 1024L);
    this.workspace = Workspace.open(settings, reader::syntax, Runnable::run);
    this.snapshot = workspace.refresh().join();
    snapshot
        .files()
        .forEach((path, file) -> {
          if (file.content() instanceof OrgText text) {
            files.put(path, new OrgFile(path, text.document(), reader.settings(text.document())));
          }
        });
    this.index = WorkspaceIndex.of(files.values().stream().map(FileIndex::of).toList());
  }

  Path root() {
    return root;
  }

  /** Returns the files as they were read. */
  WorkspaceIndex index() {
    return index;
  }

  Workspace workspace() {
    return workspace;
  }

  LinkResolver resolver(Path home) {
    return new LinkResolver(LinkIndex.of(index), List.of(root), home);
  }

  /** Returns the names that lead to places of the workspace by a symbolic link. */
  OtherNames otherNames() {
    return new OtherNames(FileLook.otherNames(settings));
  }

  /** Returns how many files or directories could not be read: a reference may lead to one. */
  int unread() {
    return snapshot.files().size() - files.size() + snapshot.problems().size();
  }

  /** Returns what a reference designates, which must be there. */
  Place place(String reference) {
    Place place = target(reference);
    if (place.isNew()) {
      throw Stopped.wrong("no file of the workspace has this path");
    }
    return place;
  }

  /** Returns the entry that a reference designates. */
  Place entry(String reference) {
    Place place = place(reference);
    if (!place.isEntry()) {
      throw Stopped.wrong("an entry is expected: FILE:LINE or id:IDENTIFIER");
    }
    return place;
  }

  /** Returns the file that a reference designates. */
  Place file(String reference) {
    Place place = place(reference);
    if (place.isEntry()) {
      throw Stopped.wrong("a file is expected, not an entry");
    }
    return place;
  }

  /** Returns what a reference designates; a file may be one that does not exist. */
  Place target(String reference) {
    if (reference.startsWith(BY_ID)) {
      return byIdentifier(reference.substring(BY_ID.length()));
    }
    Matcher byLine = BY_LINE.matcher(reference);
    if (!byLine.matches()) {
      return file(path(reference));
    }
    Place file = file(path(byLine.group(1)));
    if (file.isNew()) {
      throw Stopped.wrong("no file of the workspace has this path");
    }
    int line = Integer.parseInt(byLine.group(2)) - 1;
    OptionalInt entry = entryAt(file.existing().document(), line);
    return new Place(
        file.path(),
        file.file(),
        entry.orElseThrow(() -> Stopped.wrong("this line of the file is not a headline")));
  }

  /** Returns the entry whose headline is a line, from 0. */
  static OptionalInt entryAt(Document document, int line) {
    List<Entry> entries = document.allEntries();
    return IntStream.range(0, entries.size())
        .filter(i -> document.source().positionAt(entries.get(i).span().start()).line() == line)
        .findFirst();
  }

  /** Reads another content of a file, with the settings that it gives itself. */
  Document version(Path file, byte[] content) {
    if (!(Utf8.decode(content) instanceof Utf8.Decoded.Valid(SourceText source))) {
      throw Stopped.wrong("the version is not valid UTF-8");
    }
    return reader.read(file, source).document();
  }

  private Place byIdentifier(String id) {
    List<IdHolder> holders = index.withId(id);
    if (holders.size() != 1) {
      throw Stopped.wrong(
          holders.isEmpty()
              ? "nothing in the workspace has this identifier"
              : holders.size() + " entries or files of the workspace have this identifier");
    }
    IdHolder holder = holders.getFirst();
    OrgFile file = files.get(holder.file());
    int entry =
        holder.entry().map(found -> file.document().allEntries().indexOf(found.entry())).orElse(-1);
    return new Place(holder.file(), Optional.of(file), entry);
  }

  /** Returns a file by its path in the workspace, there or not. */
  Place file(Path path) {
    OrgFile file = files.get(path);
    if (file != null) {
      return new Place(path, Optional.of(file), -1);
    }
    Optional<FileSnapshot> unread = snapshot.file(path);
    if (unread.isPresent()) {
      throw Stopped.refused(
          "the file is read-only and cannot be shown: "
              + unread.get().readOnlyReasons().stream()
                  .map(reason -> reason.getClass().getSimpleName())
                  .toList());
    }
    if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
      throw Stopped.refused("the preferences leave this file out of the workspace");
    }
    return new Place(path, Optional.empty(), -1);
  }

  /** Returns a path as the workspace has it. */
  Path path(String written) {
    try {
      Path path = root.resolve(written).normalize();
      if (!path.startsWith(root) && path.getParent() != null) {
        // The directory may be reached through a symbolic link.
        path = path.getParent().toRealPath().resolve(path.getFileName());
      }
      if (path.startsWith(root) && !path.equals(root)) {
        return path;
      }
    } catch (InvalidPathException | IOException e) {
      // Reported below.
    }
    throw Stopped.wrong("this path is not in the workspace");
  }

  /** Returns the entries on which a clock runs, one for each clock. */
  List<Place> clocked() {
    return RunningClocks.of(index).stream()
        .map(clock -> new Place(clock.file(), Optional.of(files.get(clock.file())), clock.index()))
        .toList();
  }

  /**
   * Requires that nothing has an identifier that a change is to write: the operations look at one
   * file only.
   *
   * @param except where it may be, since it is replaced there
   */
  void requireUnused(String id, Optional<Place> except) {
    List<IdHolder> holders = new ArrayList<>(index.withId(id));
    except.ifPresent(place -> holders.removeIf(holder -> isAt(holder, place)));
    if (!holders.isEmpty()) {
      throw Stopped.refused("ID_ALREADY_USED: the workspace has this identifier");
    }
  }

  private static boolean isAt(IdHolder holder, Place place) {
    return holder.file().equals(place.path())
        && holder
            .entry()
            .map(found ->
                place.isEntry()
                    && place.existing().document().allEntries().get(place.entry()) == found.entry())
            .orElse(!place.isEntry());
  }
}
