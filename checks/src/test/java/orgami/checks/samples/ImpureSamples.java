package orgami.checks.samples;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** One offence against A5 per nested class. Never executed: the tests read the class files. */
final class ImpureSamples {
  private ImpureSamples() {}

  static final class ReadsInstant {
    static Instant now() {
      return Instant.now();
    }
  }

  static final class ReadsDateAsMethodReference {
    static final Supplier<LocalDate> TODAY = LocalDate::now;
  }

  static final class ReadsMillis {
    static long now() {
      return System.currentTimeMillis();
    }
  }

  static final class PrintsToStandardOutput {
    static void print() {
      System.out.println();
    }
  }

  static final class PrintsStackTrace {
    static void print(IllegalStateException e) {
      e.printStackTrace();
    }
  }

  static final class NamesPath {
    Path unused;
  }

  static final class ReadsStream {
    static int read(java.io.InputStream stream) throws java.io.IOException {
      return stream.read();
    }
  }

  static final class ExtendsThread extends Thread {}

  static final class UsesExecutor {
    static void run(Executor executor, Runnable task) {
      executor.execute(task);
    }
  }

  static final class UsesParallelStream {
    static long count(List<String> list) {
      return list.parallelStream().count();
    }
  }

  static final class ReadsProperty {
    static String property(String name) {
      return System.getProperty(name);
    }
  }

  static final class RandomWithoutSeed {
    static int next() {
      return new Random().nextInt();
    }
  }

  static final class DefaultZone {
    static ZoneId get() {
      return ZoneId.systemDefault();
    }
  }

  static final class DefaultTimeZone {
    static TimeZone get() {
      return TimeZone.getDefault();
    }
  }

  static final class DefaultLocale {
    static Locale get() {
      return Locale.getDefault();
    }
  }

  static final class DefaultLocaleOfCategory {
    static Locale get() {
      return Locale.getDefault(Locale.Category.FORMAT);
    }
  }

  static final class SetsLocale {
    static void set() {
      Locale.setDefault(Locale.ROOT);
    }
  }

  static final class SetsTimeZone {
    static void set(TimeZone zone) {
      TimeZone.setDefault(zone);
    }
  }

  static final class DateOfLocale {
    static DateFormat get() {
      return DateFormat.getDateInstance(DateFormat.SHORT, Locale.ROOT);
    }
  }

  static final class TimeOfLocale {
    static DateFormat get() {
      return DateFormat.getTimeInstance(DateFormat.SHORT, Locale.ROOT);
    }
  }

  static final class DateTimeOfLocale {
    static DateFormat get() {
      return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.ROOT);
    }
  }

  static final class DatePatternOfLocale {
    static DateFormat get() {
      return new SimpleDateFormat("EEE", Locale.ROOT);
    }
  }

  static final class DefaultCharset {
    static Charset get() {
      return Charset.defaultCharset();
    }
  }
}
