package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.preferences.Preferences;

/**
 * How long each command takes on a long list, as time of the processor, which depends less than the
 * elapsed one on what else the machine does. The budget is 16 ms on 10,000 items; the figures are
 * printed, and the test fails only far above it, because it still depends on it. The program prints
 * the times of all sizes and places.
 */
class ListSpeedTest {
  private static final int LONG = 10_000;
  private static final int LIMIT = 100;

  private static final int[] NESTED = {0, 1, 2, 1, 1, 0, 1, 2, 2, 0};

  private enum Shape {
    PLAIN("- ", false),
    NUMBERED("1. ", false),
    BOXES("- [ ] ", false),
    PLAIN_NESTED("- ", true),
    NUMBERED_NESTED("1. ", true),
    BOXES_NESTED("- [ ] ", true),
    /** Every tenth item has a cookie. */
    COOKIES_NESTED("- [ ] ", true, 10, " [0/3]"),
    /** Every item has one. */
    ONLY_COOKIES("- [ ] ", false, 1, " [0/0]");

    private final String start;
    private final boolean nested;
    private final int cookieEvery;
    private final String cookie;

    Shape(String start, boolean nested) {
      this(start, nested, 1, "");
    }

    Shape(String start, boolean nested, int cookieEvery, String cookie) {
      this.start = start;
      this.nested = nested;
      this.cookieEvery = cookieEvery;
      this.cookie = cookie;
    }

    /** Returns a list that a repair leaves as it is, with the caret in the text of an item. */
    ListInput list(int size, int caretItem) {
      StringBuilder text = new StringBuilder("* Head [/]\n");
      int[] numbers = new int[3];
      int[] columns = new int[4];
      int level = 0;
      int caret = 0;
      for (int i = 0; i < size; i++) {
        int next = nested ? NESTED[i % NESTED.length] : 0;
        if (next > level) {
          numbers[next] = 0;
        }
        level = next;
        numbers[level]++;
        String bullet = start.replace("1", String.valueOf(numbers[level]));
        columns[level + 1] = columns[level] + bullet.indexOf(' ') + 1;
        text.append(" ".repeat(columns[level])).append(bullet).append("some words ");
        caret = i == caretItem ? text.length() - 6 : caret;
        text.append("of item ").append(i).append(i % cookieEvery == 0 ? cookie : "").append('\n');
      }
      return ListEditing.input(text.toString(), caret, Preferences.DEFAULTS);
    }
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void isFastOnALongList(Shape shape) {
    ListInput input = shape.list(LONG, LONG / 2);
    ListEditing.COMMANDS.forEach((name, command) -> {
      double time = median(command, input, 6, 5);
      System.out.printf(
          Locale.ROOT, "MEASURE %s, %,d items, %s: %.1f ms%n", name, LONG, shape, time);
      assertTrue(time < LIMIT, name + " takes " + time + " ms");
    });
  }

  /** Returns the time of the processor for a command, in milliseconds. */
  private static double median(
      Function<ListInput, ListResult> command, ListInput input, int warmUps, int samples) {
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    double[] times = new double[samples];
    for (int i = -warmUps; i < samples; i++) {
      long start = threads.getCurrentThreadCpuTime();
      command.apply(input);
      if (i >= 0) {
        times[i] = (threads.getCurrentThreadCpuTime() - start) / 1e6;
      }
    }
    Arrays.sort(times);
    return times[samples / 2];
  }

  /** Prints every time; an argument names the only command to measure. */
  public static void main(String[] arguments) {
    System.out.printf(
        Locale.ROOT,
        "load average %.1f; ms of the processor with the caret at the start, in the middle and at the end%n",
        ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage());
    for (Shape shape : Shape.values()) {
      ListEditing.COMMANDS.forEach((name, command) -> {
        if (arguments.length > 0 && !List.of(arguments).contains(name)) {
          return;
        }
        System.out.printf("%-16s %-12s", shape, name);
        for (int size : new int[] {30, 1_000, 3_000, LONG}) {
          System.out.printf(Locale.ROOT, " |%,7d", size);
          for (int item : new int[] {1, size / 2, size - 1}) {
            ListInput input = shape.list(size, item);
            double time = median(command, input, 10 + 30_000 / size, 9);
            System.out.printf(Locale.ROOT, " %7.2f", time);
          }
        }
        System.out.println();
      });
    }
  }
}
