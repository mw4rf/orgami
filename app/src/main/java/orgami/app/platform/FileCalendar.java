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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.ical.ReadCalendar;
import orgami.engine.ical.ReadTask;

/**
 * The events and the reminders of iCalendar files, on every system (DEC-041): those that the
 * preferences name, and those of the folders that they name. They are only read, and nothing is
 * fetched from anywhere. While it is open, it looks now and then whether they have changed.
 */
public final class FileCalendar implements PlainCalendar {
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
   * @param reminders how many they have, those that are done too, each counted once whatever its
   *     repeats
   * @param unknownReminderZones how many of these have a time zone that is not known
   * @param undatedReminders how many have no date as the one they state cannot be read
   * @param repeatedReminders how many repeat, and are there once
   * @param faults by path
   */
  public record Report(
      int files,
      int events,
      int unknownZones,
      int unknownRules,
      int undated,
      int reminders,
      int unknownReminderZones,
      int undatedReminders,
      int repeatedReminders,
      Map<Path, Fault> faults) {
    public static final Report NOTHING = new Report(0, 0, 0, 0, 0, 0, 0, 0, 0, Map.of());

    public Report {
      faults = Collections.unmodifiableMap(new TreeMap<>(faults));
    }
  }

  /**
   * What was found at one place the last time, without its name.
   *
   * @param fault why nothing of it is shown, if that is so
   * @param ownExport whether it is the export of orgami, whose events are the entries of the user
   * @param counts of what it has; nothing with a fault and of an own export
   */
  public record Finding(Optional<Fault> fault, boolean ownExport, Optional<Counts> counts) {}

  /**
   * By which a change of a file is known.
   *
   * @param inFolder whether its folder is named and not itself
   */
  private record Stamp(long size, FileTime time, boolean inFolder) {}

  /**
   * What there is at the paths, before any file is read.
   *
   * @param places those of both, in the order of the preferences
   */
  private record Scan(Map<Path, Stamp> files, Map<Path, Fault> faults, List<Path> places) {
    static final Scan NOTHING = new Scan(Map.of(), Map.of(), List.of());
  }

  /** What a file has, or why nothing is known of it. */
  private record Read(Stamp stamp, ZoneId zone, Optional<ReadCalendar> calendar, Fault fault) {}

  /** By which the files of one calendar are known: those of a folder that have one name. */
  private record Place(String name, Path path) {
    /** Does not say the name. */
    @Override
    public String toString() {
      return "Place";
    }
  }

  private final Duration poll;
  private final Supplier<ZoneId> zone;

  private volatile Runnable onChange = () -> {};

  // The fields below are guarded by this object.
  private List<Path> paths = List.of();
  private Scan scan = Scan.NOTHING;
  private Map<Path, Read> known = Map.of();
  private List<ShownCalendar> shown = List.of();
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

  /**
   * Returns the same place by place, in the order of the preferences and in a folder in that of the
   * names: what stands at a number here is known to the user only.
   */
  public synchronized List<Finding> findings() {
    return scan.places.stream()
        .map(place -> {
          Read read = known.get(place);
          return read == null
              ? new Finding(Optional.ofNullable(scan.faults.get(place)), false, Optional.empty())
              : new Finding(
                  Optional.ofNullable(read.fault),
                  read.fault == null && read.calendar.isEmpty(),
                  read.calendar.map(Counts::of));
        })
        .toList();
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
    Map<Path, Read> now = new LinkedHashMap<>();
    scan.files.forEach((file, stamp) -> {
      Read before = known.get(file);
      now.put(
          file,
          before != null && before.stamp.equals(stamp) && before.zone.equals(here)
              ? before
              : read(file, stamp, here));
    });
    known = now;
    shown = shown(now);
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
    return ShownCalendar.events(shown, first, last);
  }

  @Override
  public synchronized List<SystemReminder> reminders(LocalDate doneSince) {
    return ShownCalendar.reminders(shown, doneSince);
  }

  /** A file with events and reminders is there twice, once for each. */
  @Override
  public synchronized List<CalendarInfo> calendars() {
    return ShownCalendar.infos(shown);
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
    scan = Scan.NOTHING;
    known = Map.of();
    shown = List.of();
    report = Report.NOTHING;
  }

  // --- Files -------------------------------------------------------------------

  /** In the order of the preferences, and in a folder in that of the names. */
  private static Scan scan(List<Path> paths) {
    Map<Path, Stamp> files = new LinkedHashMap<>();
    Map<Path, Fault> faults = new HashMap<>();
    Set<Path> places = new LinkedHashSet<>();
    for (Path path : paths) {
      try {
        if (Files.isDirectory(path)) {
          for (Path file : filesOf(path)) {
            places.add(file);
            look(file, true, files, faults);
          }
        } else {
          places.add(path);
          look(path, false, files, faults);
        }
      } catch (IOException e) {
        places.add(path);
        faults.put(path, Fault.UNREADABLE);
      }
    }
    // One that has left its folder meanwhile is in neither.
    places.removeIf(place -> !files.containsKey(place) && !faults.containsKey(place));
    return new Scan(files, faults, List.copyOf(places));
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
          .sorted()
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
        sum(calendars, ReadCalendar::events),
        sum(calendars, ReadCalendar::unknownZones),
        sum(calendars, ReadCalendar::unknownRules),
        sum(calendars, ReadCalendar::undated),
        sum(calendars, calendar -> calendar.tasks().size()),
        sum(calendars, ReadCalendar::unknownTaskZones),
        sum(calendars, ReadCalendar::undatedTasks),
        sum(calendars, ReadCalendar::repeatedTasks),
        faults);
  }

  private static int sum(List<ReadCalendar> calendars, ToIntFunction<ReadCalendar> count) {
    return calendars.stream().mapToInt(count).sum();
  }

  /** Returns the calendars in the order of the files. The first colour that one states is its. */
  private static List<ShownCalendar> shown(Map<Path, Read> known) {
    Map<Place, List<ReadCalendar>> places = new LinkedHashMap<>();
    known.forEach((file, read) ->
        read.calendar
            .filter(calendar -> !read.stamp.inFolder || !isNothing(calendar))
            .ifPresent(calendar -> {
              String name = name(file, read.stamp.inFolder, calendar);
              Path path = read.stamp.inFolder ? file.getParent() : file;
              places.computeIfAbsent(new Place(name, path), _ -> new ArrayList<>()).add(calendar);
            }));
    List<ShownCalendar> calendars = new ArrayList<>();
    places.forEach((place, parts) ->
        calendars.add(
            new ShownCalendar(
                place.name,
                parts.stream()
                    .flatMap(part -> part.color().flatMap(ShownCalendar::color).stream())
                    .findFirst(),
                Origin.FILE,
                parts)));
    return ShownCalendar.colored(calendars);
  }

  /**
   * Whether a file has nothing to show and states no name, as that of an event that was cancelled.
   * In a folder its own name may be the identity of that event, which is no name of a calendar.
   */
  private static boolean isNothing(ReadCalendar calendar) {
    return calendar.name().isEmpty() && calendar.events() == 0 && calendar.tasks().isEmpty();
  }

  /**
   * Returns the name of a calendar: its own, else that of the file. A folder of a synchronisation
   * tool has a file for each event or reminder, named after its identity, which no user has ever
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
                  && onlyIdentity(calendar).filter(name::equals).isPresent()
              ? folder.toString()
              : name;
        });
  }

  /** Returns the identity that all of its events and reminders have, if there is one only. */
  private static Optional<String> onlyIdentity(ReadCalendar calendar) {
    Set<String> ofTasks =
        calendar.tasks().stream().map(ReadTask::uid).collect(Collectors.toUnmodifiableSet());
    if (ofTasks.isEmpty()) {
      return calendar.onlyIdentity();
    }
    return ofTasks.size() == 1
        ? ofTasks.stream()
            .filter(uid -> !uid.isEmpty())
            .filter(uid ->
                calendar.events() == 0 || calendar.onlyIdentity().filter(uid::equals).isPresent())
            .findFirst()
        : Optional.empty();
  }
}
