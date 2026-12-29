package orgami.orgcore.fuzz;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.random.RandomGenerator;

/** Damages a text: lines and characters are deleted, duplicated, swapped or taken from another. */
final class Mutator {
  private Mutator() {}

  static String mutate(RandomGenerator random, String text, String other) {
    String result = text;
    for (int i = random.nextInt(1, 6); i > 0; i--) {
      result =
          random.nextBoolean() ? lines(random, result, other) : characters(random, result, other);
    }
    return result;
  }

  private static String lines(RandomGenerator random, String text, String other) {
    // The terminators stay with their lines.
    List<String> lines = new ArrayList<>(split(text));
    int at = random.nextInt(lines.size());
    int end = Math.min(lines.size(), at + random.nextInt(1, 4));
    switch (random.nextInt(4)) {
      case 0 -> lines.subList(at, end).clear();
      case 1 -> lines.addAll(random.nextInt(lines.size() + 1), List.copyOf(lines.subList(at, end)));
      case 2 -> Collections.swap(lines, at, random.nextInt(lines.size()));
      default -> {
        List<String> source = split(other);
        int from = random.nextInt(source.size());
        lines.addAll(at, source.subList(from, Math.min(source.size(), from + 4)));
      }
    }
    return String.join("", lines);
  }

  private static List<String> split(String text) {
    return Arrays.asList(text.split("(?<=\n)", -1));
  }

  private static String characters(RandomGenerator random, String text, String other) {
    if (text.isEmpty()) {
      return other.substring(0, random.nextInt(other.length() + 1));
    }
    StringBuilder result = new StringBuilder(text);
    int at = random.nextInt(text.length());
    int end = Math.min(text.length(), at + random.nextInt(1, 5));
    switch (random.nextInt(4)) {
      case 0 -> result.delete(at, end);
      case 1 -> result.insert(random.nextInt(text.length() + 1), text, at, end);
      case 2 -> {
        int with = random.nextInt(text.length());
        result.setCharAt(at, text.charAt(with));
        result.setCharAt(with, text.charAt(at));
      }
      default -> {
        int from = random.nextInt(other.length() + 1);
        result.insert(at, other, from, Math.min(other.length(), from + random.nextInt(1, 20)));
      }
    }
    return result.toString();
  }
}
