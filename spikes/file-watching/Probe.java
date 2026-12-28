import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What each mechanism reports, event by event, for one occurrence of each awkward case. */
final class Probe {
  private static final String MECHANISMS =
      "poll-1000,watchservice,fsevents-0,fsevents-hint-50,kqueue-files,kqueue-dir,library,"
          + "library-nohash";
  private static final int SHOWN = 7;

  private Probe() {}

  interface Case {
    void run(Path directory, Path outside) throws Exception;
  }

  static void run(Path base, String selection) throws Exception {
    Map<String, Case> cases = new LinkedHashMap<>();
    cases.put("write in place", (d, o) -> Files.write(d.resolve("note-000.txt"), Bench.text(9)));
    cases.put(
        "rename over",
        (d, o) -> {
          Files.write(d.resolve(".note-000.txt.tmp"), Bench.text(9));
          Files.move(
              d.resolve(".note-000.txt.tmp"),
              d.resolve("note-000.txt"),
              StandardCopyOption.ATOMIC_MOVE);
        });
    cases.put("emacs, first save", (d, o) -> emacs(d, false, true));
    cases.put("emacs, two saves 2 s apart", (d, o) -> emacs(d, true, true));
    cases.put("emacs, two saves, no lock file", (d, o) -> emacs(d, true, false));
    cases.put(
        "write, file kept open 3 s",
        (d, o) -> {
          try (FileChannel channel =
              FileChannel.open(d.resolve("note-000.txt"), StandardOpenOption.APPEND)) {
            channel.write(java.nio.ByteBuffer.wrap(Bench.text(1)));
            channel.force(true);
            Thread.sleep(3000);
          }
        });
    cases.put(
        "modification time only",
        (d, o) ->
            Files.setLastModifiedTime(
                d.resolve("note-000.txt"), FileTime.fromMillis(1_700_000_000_000L)));
    cases.put(
        "same size, modification time put back",
        (d, o) -> {
          Path file = d.resolve("note-000.txt");
          FileTime time = Files.getLastModifiedTime(file);
          byte[] bytes = Files.readAllBytes(file);
          bytes[0]++;
          Files.write(file, bytes);
          Files.setLastModifiedTime(file, time);
        });
    cases.put(
        "create and delete at once",
        (d, o) -> {
          Files.write(d.resolve("short-lived.txt"), Bench.text(1));
          Files.delete(d.resolve("short-lived.txt"));
        });
    cases.put(
        "write in an existing subdirectory",
        (d, o) -> Files.write(d.resolve("sub/inner.txt"), Bench.text(2)));
    cases.put(
        "new subdirectory, then a file in it",
        (d, o) -> {
          Files.createDirectory(d.resolve("later"));
          Thread.sleep(2500);
          Files.write(d.resolve("later/inner.txt"), Bench.text(2));
        });
    cases.put(
        "target of a symbolic link, outside",
        (d, o) -> Files.write(o.resolve("target.txt"), Bench.text(77)));
    cases.put(
        "accented name (NFC)", (d, o) -> Files.write(d.resolve("caf\u00e9.txt"), Bench.text(1)));
    cases.put(
        "directory renamed, recreated 3 s later, file written 3 s later",
        (d, o) -> {
          Files.move(d, d.resolveSibling(d.getFileName() + "-moved"));
          recreate(d);
        });
    cases.put(
        "directory deleted, recreated 3 s later, file written 3 s later",
        (d, o) -> {
          Bench.deleteTree(d);
          recreate(d);
        });
    cases.put(
        "storm: 5000 files created",
        (d, o) -> {
          for (int i = 0; i < 5000; i++) {
            Files.writeString(d.resolve("storm-" + i + ".txt"), "x");
          }
        });

    int number = 0;
    for (Map.Entry<String, Case> entry : cases.entrySet()) {
      number++;
      if (!selection.equals("all") && !Set.of(selection.split(",")).contains("" + number)) {
        continue;
      }
      if (entry.getKey().startsWith("emacs") && !Bench.available("emacs")) {
        System.out.println("\n" + number + ". " + entry.getKey() + ": skipped, no emacs");
        continue;
      }
      probe(base, number, entry.getKey(), entry.getValue(), false);
    }
    if (selection.equals("all") || Set.of(selection.split(",")).contains("link")) {
      probe(
          base,
          number + 1,
          "write in place, directory watched through a symbolic link",
          cases.get("write in place"),
          true);
    }
    if (selection.equals("all") || Set.of(selection.split(",")).contains("slow")) {
      slowConsumer(base);
    }
  }

  private static void probe(Path base, int number, String title, Case body, boolean link)
      throws Exception {
    Path directory = Files.createDirectory(base.resolve("case-" + number));
    Path outside = Files.createDirectory(base.resolve("outside-" + number));
    Bench.populate(directory, 5);
    Files.createDirectory(directory.resolve("sub"));
    Files.write(directory.resolve("sub/inner.txt"), Bench.text(1));
    Files.write(outside.resolve("target.txt"), Bench.text(1));
    Files.createSymbolicLink(directory.resolve("linked.txt"), outside.resolve("target.txt"));
    Path watched =
        link ? Files.createSymbolicLink(base.resolve("link-" + number), directory) : directory;
    Object inode = Files.getAttribute(directory.resolve("note-000.txt"), "unix:ino");
    List<Bench.Record> records = Bench.start(watched, MECHANISMS);
    int[] marks = records.stream().mapToInt(Bench.Record::size).toArray();

    System.out.println("\n" + number + ". " + title);
    long time = System.nanoTime();
    body.run(directory, outside);
    long took = (System.nanoTime() - time) / 1_000_000;
    Path file = directory.resolve("note-000.txt");
    Path backup = directory.resolve("note-000.txt~");
    System.out.printf(
        "   took %d ms; note-000.txt %s; backup %s%n",
        took,
        !Files.exists(file)
            ? "absent"
            : Files.getAttribute(file, "unix:ino").equals(inode) ? "same inode" : "new inode",
        !Files.exists(backup)
            ? "none"
            : Files.getAttribute(backup, "unix:ino").equals(inode)
                ? "is the original inode"
                : "is another inode");
    Thread.sleep(5000);
    for (int i = 0; i < marks.length; i++) {
      print(records.get(i).detector.name(), records.get(i).from(marks[i]), time);
      try {
        records.get(i).detector.close();
      } catch (Exception | Error e) {
        System.out.println("   close failed: " + e);
      }
    }
  }

  private static void emacs(Path directory, boolean twice, boolean lockFiles) throws Exception {
    Bench.emacs(directory.resolve("note-000.txt"), twice, lockFiles);
  }

  private static void recreate(Path directory) throws Exception {
    Thread.sleep(3000);
    Files.createDirectory(directory);
    Thread.sleep(3000);
    Files.write(directory.resolve("after.txt"), Bench.text(3));
  }

  /** Consecutive identical events are folded; times are those of the first one. */
  private static void print(String mechanism, List<Bench.Event> events, long start) {
    List<String> shown = new ArrayList<>();
    String previous = null;
    int repeated = 0;
    for (Bench.Event event : events) {
      String text = (event.name() == null ? "(no name)" : event.name()) + " " + event.kind();
      if (text.equals(previous)) {
        repeated++;
        continue;
      }
      if (repeated > 0) {
        shown.add("    (repeated " + repeated + " times)");
        repeated = 0;
      }
      shown.add("    " + (event.nano() - start) / 1_000_000 + " ms " + text);
      previous = text;
    }
    if (repeated > 0) {
      shown.add("    (repeated " + repeated + " times)");
    }
    long names = events.stream().map(Bench.Event::name).distinct().count();
    System.out.printf("   %s: %d events, %d names%n", mechanism, events.size(), names);
    shown.stream().limit(SHOWN).forEach(System.out::println);
    if (shown.size() > SHOWN) {
      System.out.println("    ... " + (shown.size() - SHOWN) + " more lines");
    }
    events.stream()
        .map(Bench.Event::kind)
        .filter(
            kind ->
                kind.contains("OVERFLOW") || kind.contains("Dropped") || kind.contains("MustScan"))
        .distinct()
        .forEach(kind -> System.out.println("    LOSS REPORTED: " + kind));
  }

  /** Blocks the FSEvents call-back while many files change, to see how loss is reported. */
  private static void slowConsumer(Path base) throws Exception {
    Path directory = Files.createDirectory(base.resolve("slow"));
    Bench.Record record = new Bench.Record(new FsEventsDetector(0));
    record.detector.start(
        directory,
        (name, kind) -> {
          if (record.size() == 0) {
            try {
              Thread.sleep(40_000);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          record.event(name, kind);
        });
    Thread.sleep(500);
    System.out.println("\nslow consumer: call-back blocked 40 s, 60000 files created meanwhile");
    long time = System.nanoTime();
    for (int i = 0; i < 60_000; i++) {
      Files.createFile(directory.resolve("slow-" + i));
    }
    System.out.printf("   creation took %d ms%n", (System.nanoTime() - time) / 1_000_000);
    Thread.sleep(50_000);
    print("fsevents-0", record.from(0), time);
    record.detector.close();
  }
}
