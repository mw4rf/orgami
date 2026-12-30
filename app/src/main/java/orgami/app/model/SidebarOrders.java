package orgami.app.model;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import orgami.app.session.FilesOnDisk;
import orgami.engine.preferences.SidebarPreferences.Group;

/** The orders that the user has chosen for the groups of the sidebar. A value. */
public record SidebarOrders(SidebarOrder notes, SidebarOrder files) {
  public static final SidebarOrders DEFAULT =
      new SidebarOrders(SidebarOrder.TITLE, SidebarOrder.TITLE);

  public SidebarOrders {
    Objects.requireNonNull(notes);
    Objects.requireNonNull(files);
  }

  public SidebarOrders withNotes(SidebarOrder order) {
    return new SidebarOrders(order, files);
  }

  public SidebarOrders withFiles(SidebarOrder order) {
    return new SidebarOrders(notes, order);
  }

  /** Returns the times of the files that the groups that are shown need. */
  public Set<FilesOnDisk.Time> times(List<Group> groups) {
    Set<FilesOnDisk.Time> times = EnumSet.noneOf(FilesOnDisk.Time.class);
    if (groups.contains(Group.NOTES)) {
      notes.time().ifPresent(times::add);
    }
    if (groups.contains(Group.FILES)) {
      files.time().ifPresent(times::add);
    }
    return times;
  }
}
