package orgami.app.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.scene.paint.Color;
import orgami.engine.ical.Occurrence;
import orgami.engine.ical.ReadCalendar;
import orgami.engine.query.Days;

/**
 * The calendar of iCalendar files, on every system (DEC-041): those that the preferences name, and
 * those of the folders that they name. They are only read, and nothing is fetched from anywhere.
 * While it is open, it looks now and then whether they have changed.
 */
public final class FileCalendar implements SystemCalendar {
  /** No calendar of a person is as large, and what is larger is not read at all. */
  static final int LARGEST_MB = 20;

  private static final int LARGEST = LARGEST_MB * 1024 * 1024;
  private static final String EXTENSION = ".ics";

  /** Why nothing of a file or a folder is shown. */
  public enum Fault {
    MISSING,
    UNREADABLE,
    TOO_LARGE,
    NOT_A_CALENDAR
  }

  /**
   * What was found the last time.
   *
   * @param files how many were read
   * @param events how many they have, each counted once whatever its repeats
   * @param unknownZones how many have a time zone that is not known
   * @param unknownRules how many repeat in a way that is not understood
   * @param undated how many are left out as their start cannot be read
   * @param faults by path
   */
  public record Report(
      int files,
      int events,
      int unknownZones,
      int unknownRules,
      int undated,
      Map<Path, Fault> faults) {
    public static final Report NOTHING = new Report(0, 0, 0, 0, 0, Map.of());

    public Report {
      faults = Collections.unmodifiableMap(new TreeMap<>(faults));
    }
  }

  /**
   * By which a change of a file is known.
   *
   * @param inFolder whether its folder is named and not itself
   */
  private record Stamp(long size, FileTime time, boolean inFolder) {}

  /** What there is at the paths, before any file is read. */
  private record Scan(Map<Path, Stamp> files, Map<Path, Fault> faults) {}

  /** What a file has, or why nothing is known of it. */
  private record Read(Stamp stamp, ZoneId zone, Optional<ReadCalendar> calendar, Fault fault) {}

  private final Duration poll;
  private final Supplier<ZoneId> zone;

  private volatile Runnable onChange = () -> {};

  // The fields below are guarded by this object.
  private List<Path> paths = List.of();
  private Scan scan = new Scan(Map.of(), Map.of());
  private Map<Path, Read> known = Map.of();
  private Report report = Report.NOTHING;

  /** Null while it is closed. */
  private ScheduledExecutorService poller;

  /**
   * @param poll how often to look for changes
   * @param zone that of the user, asked each time
   */
  public FileCalendar(Duration poll, Supplier<ZoneId> zone) {
    this.poll = poll;
    this.zone = zone;
  }

  /** Sets the files and the folders to be read by the next {@link #open}. */
  public synchronized void setPaths(List<Path> paths) {
    this.paths = List.copyOf(paths);
  }

  /** Returns what {@link #open} has found. */
  public synchronized Report report() {
    return report;
  }

  /** Reads the files that have changed. No system asks the user for anything. */
  @Override
  public synchronized State open(boolean mayAsk) {
    if (paths.isEmpty()) {
      close();
      return State.NOT_AVAILABLE;
    }
    ZoneId here = zone.get();
    // Before the reading: a change that comes during it is seen as one.
    scan = scan(paths);
    Map<Path, Read> now = new HashMap<>();
    scan.files.forEach((file, stamp) -> {
      Read before = known.get(file);
      now.put(
          file,
          before != null && before.stamp.equals(stamp) && before.zone.equals(here)
              ? before
              : read(file, stamp, here));
    });
    known = now;
    report = report(now, scan.faults);
    if (poller == null) {
      poller =
          Executors.newSingleThreadScheduledExecutor(
              work -> Thread.ofPlatform().daemon().name("orgami-calendar-poll").unstarted(work));
      poller.scheduleWithFixedDelay(
          this::look, poll.toMillis(), poll.toMillis(), TimeUnit.MILLISECONDS);
    }
    return report.files == 0 && !report.faults.isEmpty() ? State.FAILED : State.ALLOWED;
  }

  private void look() {
    List<Path> places;
    Scan last;
    synchronized (this) {
      places = paths;
      last = scan;
    }
    // Without the lock: a drive that does not answer must not keep the others waiting.
    boolean changed = !scan(places).equals(last);
    synchronized (this) {
      if (changed && poller != null && scan == last) {
        onChange.run();
      }
    }
  }

  @Override
  public synchronized List<SystemEvent> events(LocalDate first, LocalDate last) {
    Days days = new Days(first, last);
    List<SystemEvent> events = new ArrayList<>();
    known.forEach((file, read) ->
        read.calendar.ifPresent(calendar -> {
          String name = name(file, read.stamp.inFolder, calendar);
          Optional<String> color = calendar.color().flatMap(FileCalendar::color);
          for (Occurrence one : calendar.on(days)) {
            events.add(
                new SystemEvent(
                    one.title(),
                    one.start(),
                    one.end(),
                    one.wholeDay(),
                    name,
                    color,
                    one.place(),
                    false));
          }
        }));
    return events;
  }

  /** None yet: M16-T08 gives them. */
  @Override
  public List<CalendarInfo> calendars() {
    return List.of();
  }

  @Override
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  @Override
  public synchronized void close() {
    if (poller != null) {
      poller.shutdownNow();
      poller = null;
    }
    scan = new Scan(Map.of(), Map.of());
    known = Map.of();
    report = Report.NOTHING;
  }

  // --- Files -------------------------------------------------------------------

  private static Scan scan(List<Path> paths) {
    Map<Path, Stamp> files = new HashMap<>();
    Map<Path, Fault> faults = new HashMap<>();
    for (Path path : paths) {
      try {
        if (Files.isDirectory(path)) {
          for (Path file : filesOf(path)) {
            look(file, true, files, faults);
          }
        } else {
          look(path, false, files, faults);
        }
      } catch (IOException e) {
        faults.put(path, Fault.UNREADABLE);
      }
    }
    return new Scan(files, faults);
  }

  /** Those with the right name, and not those of a program that is writing one. */
  private static List<Path> filesOf(Path folder) throws IOException {
    try (Stream<Path> all = Files.list(folder)) {
      return all.filter(
              file -> {
                String name = file.getFileName().toString();
                return !name.startsWith(".") && name.toLowerCase(Locale.ROOT).endsWith(EXTENSION);
              })
          .filter(file -> !Files.isDirectory(file))
          .toList();
    } catch (UncheckedIOException e) {
      throw e.getCause();
    }
  }

  private static void look(
      Path file, boolean inFolder, Map<Path, Stamp> files, Map<Path, Fault> faults) {
    try {
      BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
      if (!attributes.isRegularFile()) {
        // Reading a pipe could wait for ever.
        faults.put(file, Fault.UNREADABLE);
      } else if (attributes.size() > LARGEST) {
        faults.put(file, Fault.TOO_LARGE);
      } else {
        files.putIfAbsent(
            file, new Stamp(attributes.size(), attributes.lastModifiedTime(), inFolder));
      }
    } catch (NoSuchFileException e) {
      if (!inFolder) {
        faults.put(file, Fault.MISSING);
      }
    } catch (IOException e) {
      faults.put(file, Fault.UNREADABLE);
    }
  }

  private static Read read(Path file, Stamp stamp, ZoneId zone) {
    byte[] bytes;
    try (InputStream in = Files.newInputStream(file)) {
      bytes = in.readNBytes(LARGEST + 1);
    } catch (IOException e) {
      return new Read(stamp, zone, Optional.empty(), Fault.UNREADABLE);
    }
    if (bytes.length > LARGEST) {
      return new Read(stamp, zone, Optional.empty(), Fault.TOO_LARGE);
    }
    if (ReadCalendar.isOwnExport(bytes)) {
      // Its events are the entries of the user, which are shown already.
      return new Read(stamp, zone, Optional.empty(), null);
    }
    Optional<ReadCalendar> calendar = ReadCalendar.of(bytes, zone);
    return new Read(stamp, zone, calendar, calendar.isEmpty() ? Fault.NOT_A_CALENDAR : null);
  }

  private static Report report(Map<Path, Read> known, Map<Path, Fault> scanned) {
    Map<Path, Fault> faults = new HashMap<>(scanned);
    known.forEach((file, read) -> {
      if (read.fault != null) {
        faults.put(file, read.fault);
      }
    });
    List<ReadCalendar> calendars =
        known.values().stream().flatMap(read -> read.calendar.stream()).toList();
    return new Report(
        known.size() - (faults.size() - scanned.size()),
        calendars.stream().mapToInt(ReadCalendar::events).sum(),
        calendars.stream().mapToInt(ReadCalendar::unknownZones).sum(),
        calendars.stream().mapToInt(ReadCalendar::unknownRules).sum(),
        calendars.stream().mapToInt(ReadCalendar::undated).sum(),
        faults);
  }

  /**
   * Returns the name of a calendar: its own, else that of the file. A folder of a synchronisation
   * tool has a file for each event, named after the identity of the event, which no user has ever
   * seen: there the folder is the calendar.
   */
  private static String name(Path file, boolean inFolder, ReadCalendar calendar) {
    return calendar
        .name()
        .orElseGet(() -> {
          String name = file.getFileName().toString();
          if (name.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            name = name.substring(0, name.length() - EXTENSION.length());
          }
          Path folder = file.getParent().getFileName();
          return inFolder
                  && folder != null
                  && calendar.onlyIdentity().filter(name::equals).isPresent()
              ? folder.toString()
              : name;
        });
  }

  /** Returns {@code #rrggbb}, or nothing for what is no colour. */
  static Optional<String> color(String written) {
    try {
      Color color = Color.web(written);
      return Optional.of("#" + color.toString().substring(2, 8));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
