package orgami.app.spike.timegrid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.Slot;

/** A scripted sequence of input, one step per pulse; the same steps for every renderer. */
enum Scenario {
  /** Nothing changes: the pacing of the machine itself. */
  IDLE {
    @Override
    IntConsumer steps(WeekGrid grid) {
      return frame -> {};
    }
  },

  /** Scrolls over the whole day and back, 12 pixels (12 minutes) per pulse. */
  SCROLL {
    @Override
    IntConsumer steps(WeekGrid grid) {
      grid.scrollTo(0);
      return frame -> grid.scrollTo(wave(12 * frame, grid.maxTop()));
    }
  },

  /** Drags entries, one after the other, up and down by four hours and across the days. */
  MOVE {
    @Override
    IntConsumer steps(WeekGrid grid) {
      return drags(grid, 0.5, 240);
    }
  },

  /** Drags the end of entries up and down by two hours. */
  RESIZE {
    @Override
    IntConsumer steps(WeekGrid grid) {
      return drags(grid, 1, 120);
    }
  };

  private static final int DRAG_FRAMES = 60;

  String label() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Prepares the grid and returns the action of each pulse, given its number. */
  abstract IntConsumer steps(WeekGrid grid);

  /** Goes from 0 to the limit and back, at constant speed. */
  static double wave(double distance, double limit) {
    if (limit <= 0) {
      return 0;
    }
    double position = distance % (2 * limit);
    return position <= limit ? position : 2 * limit - position;
  }

  /**
   * One gesture per second: a press, a move of more than one snapping step per pulse, so that every
   * pulse changes the display, and a release, which lays out the day again.
   *
   * @param grip where the entry is taken: 0.5 in the middle, 1 at its bottom edge
   */
  private static IntConsumer drags(WeekGrid grid, double grip, double reach) {
    grid.scrollTo(grid.maxTop() / 2);
    List<Integer> entries = largeEntries(grid);
    SyntheticMouse mouse = new SyntheticMouse(grid);
    double[] origin = new double[2];
    return frame -> {
      int step = frame % DRAG_FRAMES;
      if (step == 0) {
        int id = entries.get(frame / DRAG_FRAMES % entries.size());
        Box box = grid.state().geometry.boxOf(grid.state().model.slot(id));
        origin[0] = box.x() + box.width() / 2;
        origin[1] = box.y() + Math.min(box.height() * grip, box.height() - 2);
        mouse.press(origin[0], origin[1]);
        return;
      }
      double x = origin[0];
      if (grip < 1) {
        double span = grid.state().geometry.width() - origin[0] - 1;
        x += wave(20 * step, span);
      }
      double y = origin[1] + wave(16 * step, reach);
      if (step < DRAG_FRAMES - 1) {
        mouse.drag(x, y);
      } else {
        mouse.release(x, y);
      }
    };
  }

  /** Entries of an hour or more around the middle of the day, the same for every renderer. */
  private static List<Integer> largeEntries(WeekGrid grid) {
    List<Slot> slots = new ArrayList<>();
    grid.state().model.forEachBetween(9 * 60, 12 * 60, slots::add);
    return slots.stream()
        .map(Slot::entry)
        .filter(entry -> entry.length() >= 60 && entry.end() <= 14 * 60)
        .sorted(Comparator.comparingInt(entry -> entry.id()))
        .map(entry -> entry.id())
        .toList();
  }
}
