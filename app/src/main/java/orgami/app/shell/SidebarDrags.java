package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import orgami.app.command.CommandId;
import orgami.app.controls.LineDrag;
import orgami.app.controls.LineDrag.Mark;
import orgami.app.controls.LineDrag.Reception;
import orgami.app.controls.RowDrag;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem.Directory;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.Note;
import orgami.app.model.SidebarItem.NoteFolder;
import orgami.app.model.SidebarItem.OrgFile;
import orgami.app.model.SidebarItem.Pinned;
import orgami.app.model.SidebarItem.Recent;
import orgami.app.model.SidebarItem.Section;
import orgami.app.session.SessionState;
import orgami.app.views.WriterChanges;
import orgami.app.write.SelectedEntry;
import orgami.app.write.StructureChanges;

/**
 * What is dragged over the sidebar: files and folders go to a folder, a pinned file goes elsewhere
 * among the pinned, and the entries of a list go to a file. Each drop does what a command does.
 * Used on the JavaFX Application Thread.
 */
final class SidebarDrags {
  private final Messages messages;
  private final SidebarView sidebar;
  private final SidebarActions pins;
  private final FileActions files;
  private final StructureActions structure;
  private final WriterChanges changes;
  private final Supplier<SessionState> state;

  /**
   * @param changes says why a file cannot be written
   */
  SidebarDrags(
      Messages messages,
      SidebarView sidebar,
      SidebarActions pins,
      FileActions files,
      StructureActions structure,
      WriterChanges changes,
      Supplier<SessionState> state) {
    this.messages = messages;
    this.sidebar = sidebar;
    this.pins = pins;
    this.files = files;
    this.structure = structure;
    this.changes = changes;
    this.state = state;
  }

  private static Optional<Path> file(Key line) {
    return switch (line) {
      case OrgFile(Path path, _) -> Optional.of(path);
      case Note(Path path) -> Optional.of(path);
      case Pinned(var place) -> Optional.of(place.file());
      case Recent(var place) -> Optional.of(place.file());
      default -> Optional.empty();
    };
  }

  /** The title of the notes is the line of their folder, if there is one only. */
  private Optional<Path> folder(Key line) {
    return switch (line) {
      case Directory(Path path) -> Optional.of(path);
      case NoteFolder(Path path) -> Optional.of(path);
      case Section section when section == Section.NOTES -> pins.notesFolder();
      default -> Optional.empty();
    };
  }

  // --- Files and folders -----------------------------------------------------

  /** Returns what the line of a file or a folder does over the others; nothing for other lines. */
  Optional<LineDrag> ofLine(Key line) {
    return file(line)
        .or(() -> line instanceof Section ? Optional.empty() : folder(line))
        .map(path ->
            (target, lower) ->
                line instanceof Pinned && target instanceof Pinned(var other)
                    ? pins.reorder(path, other.file(), lower)
                        .map(move -> new Reception(lower ? Mark.AFTER : Mark.BEFORE, move))
                        .orElse(Reception.NONE)
                    : toFolder(line, path, target));
  }

  private Reception toFolder(Key line, Path path, Key target) {
    Optional<String> obstacle = files.obstacleToMove(line);
    if (obstacle.isPresent()) {
      return refused(path, obstacle.get(), CommandId.MOVE_FILE.action());
    }
    Optional<Path> folder = folder(target);
    if (folder.isEmpty()) {
      return refused(
          path,
          messages.text(
              line instanceof Pinned ? "sidebar.drop.pinned" : "sidebar.drop.folders-only"),
          CommandId.MOVE_FILE.action());
    }
    Path to = folder.get();
    if (to.equals(path.getParent()) || to.equals(path)) {
      return Reception.PRESENT;
    }
    if (to.startsWith(path)) {
      return refused(
          path, messages.text("write.reason.inside-itself"), CommandId.MOVE_FILE.action());
    }
    if (state.get().content().files().containsKey(to.resolve(path.getFileName()))) {
      return refused(path, messages.text("write.reason.file-exists"), CommandId.MOVE_FILE.action());
    }
    return new Reception(Mark.INTO, () -> files.moveTo(line, to));
  }

  private Reception refused(Path about, String reason, String operation) {
    return new Reception(Mark.REFUSED, () -> files.refuse(about, reason, operation));
  }

  // --- Entries ---------------------------------------------------------------

  /** Returns what has the rows of a list dragged onto the files of the sidebar. */
  RowDrag ofEntries() {
    return new RowDrag() {
      @Override
      public Optional<String> obstacle(EntryRow row) {
        return changes
            .obstacle(new SelectedEntry(row.entry()))
            .map(why -> messages.text("row.not-refiled", why));
      }

      @Override
      public void refused(EntryRow row, String obstacle) {
        files.refuse(row.entry().file().path(), obstacle, CommandId.REFILE_TO_FILE.action());
      }

      @Override
      public void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
        sidebar.bring((line, _) -> toFile(rows, line), sceneX, sceneY);
      }

      @Override
      public void drop(List<EntryRow> rows) {
        sidebar.letGo();
      }

      @Override
      public void cancel() {
        sidebar.sendAway();
      }
    };
  }

  private Reception toFile(List<EntryRow> rows, Key line) {
    String operation = CommandId.REFILE_TO_FILE.action();
    List<SelectedEntry> entries =
        StructureChanges.outermost(rows.stream().map(EntryRow::entry).toList());
    Optional<Path> file = file(line);
    if (file.isEmpty()) {
      return refused(
          entries.getFirst().path(), messages.text("sidebar.drop.files-only"), operation);
    }
    Path to = files.now(file.get());
    Optional<Reception> obstructed =
        Stream.concat(Stream.of(to), entries.stream().map(SelectedEntry::path))
            .distinct()
            .flatMap(
                path -> changes.obstacle(path).map(why -> refused(path, why, operation)).stream())
            .findFirst()
            .or(() -> structure.obstacle().map(why -> refused(to, why, operation)));
    if (obstructed.isPresent()) {
      return obstructed.get();
    }
    return StructureChanges.notAtTopOf(to, entries).isEmpty()
        ? Reception.PRESENT
        : new Reception(
            Mark.INTO,
            () -> structure.refileTo(rows.stream().map(EntryRow::entry).distinct().toList(), to));
  }
}
