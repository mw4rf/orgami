package orgami.app.model;

import java.util.Objects;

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

  /** Whether one of them needs the times of the files. */
  public boolean needTimes() {
    return notes.isByTime() || files.isByTime();
  }
}
