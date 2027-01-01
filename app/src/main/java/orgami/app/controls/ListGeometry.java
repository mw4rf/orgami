package orgami.app.controls;

import orgami.app.model.AgendaList;
import orgami.app.model.ListItem;

/** Where each line of a list is, in pixels from the top of the list. Immutable. */
final class ListGeometry {
  /** The heights of the lines, by kind. */
  record Heights(double row, double group, double block, double body) {
    double of(ListItem item) {
      return switch (item) {
        case ListItem.BlockTitle _ -> block;
        case ListItem.GroupTitle _, ListItem.ReminderTitle _ -> group;
        case ListItem.TotalRow _, ListItem.FileText _ -> group;
        case ListItem.BodyLine _ -> body;
        case ListItem.EntryRow _, ListItem.EventRow _, ListItem.ReminderRow _, ListItem.Notice _ ->
            row;
      };
    }
  }

  /** The top of each line, then the bottom of the last one. */
  private final double[] tops;

  ListGeometry(AgendaList list, Heights heights) {
    tops = new double[list.size() + 1];
    for (int i = 0; i < list.size(); i++) {
      tops[i + 1] = tops[i] + heights.of(list.items().get(i));
    }
  }

  double height() {
    return tops[tops.length - 1];
  }

  double top(int index) {
    return tops[index];
  }

  double bottom(int index) {
    return tops[index + 1];
  }

  /** Returns the line at a position; the first or the last one for a position outside, or -1. */
  int at(double y) {
    int low = 0;
    int high = tops.length - 2;
    while (low < high) {
      int middle = (low + high + 1) >>> 1;
      if (tops[middle] <= y) {
        low = middle;
      } else {
        high = middle - 1;
      }
    }
    return Math.min(low, high);
  }
}
