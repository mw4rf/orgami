package orgami.checks.samples;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Code that must pass every rule in every module: what the compiler generates for modern Java, and
 * the calls next to the forbidden ones. Never executed: the tests read the class files.
 */
final class InnocentSample {
  private static final AtomicInteger COUNTER = new AtomicInteger();
  private static final Map<String, Integer> CACHE = new ConcurrentHashMap<>();

  private InnocentSample() {}

  enum Color {
    RED,
    GREEN
  }

  sealed interface Shape {}

  record Circle(double radius, Color color) implements Shape {}

  record Square(double side, List<String> names) implements Shape {}

  static String lambdas(List<String> list) {
    Function<String, String> suffix = text -> text + list.size() + '.';
    return list.stream().map(suffix).map(String::strip).toList().toString();
  }

  static int enumSwitch(Color color) {
    return switch (color) {
      case RED -> 1;
      case GREEN -> 2;
    };
  }

  /** An enum of another compilation unit: the compiler adds a synthetic class for the switch. */
  static int foreignEnumSwitch(DayOfWeek day) {
    switch (day) {
      case MONDAY:
        return 1;
      default:
        return 0;
    }
  }

  static String patternSwitch(Object object) {
    return switch (object) {
      case Circle(double radius, Color color) when radius > 1 -> "large " + color;
      case Circle circle -> "small " + circle.radius();
      case Square square -> "square " + square;
      case Color color when color == Color.RED -> "red";
      case String text -> text;
      default -> object.getClass().getSimpleName() + object.getClass().getPackageName();
    };
  }

  /** A qualified enum constant as a label is a constant that the compiler builds from its name. */
  static int enumConstantInPatternSwitch(Object object) {
    return switch (object) {
      case Color.RED -> 1;
      case DayOfWeek.MONDAY -> 2;
      default -> 0;
    };
  }

  static Color enumLookup(String name) {
    assert !name.isEmpty() : "empty name";
    return Color.valueOf(name);
  }

  static Object mixedConditional(boolean flag) {
    var value = flag ? "a" : Integer.valueOf(1);
    return List.of(value, "b", 2);
  }

  static int allowedNeighbours(int[] from, int[] to, String key) {
    System.arraycopy(from, 0, to, 0, from.length);
    int[] copy = to.clone();
    CACHE.put(key, COUNTER.incrementAndGet());
    return new Random(1).nextInt() + LocalDate.of(2026, 1, 1).getYear() + copy.length;
  }

  static String nameOf(Class<?> type) {
    return type.getName();
  }
}
