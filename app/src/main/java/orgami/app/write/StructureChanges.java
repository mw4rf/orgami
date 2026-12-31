package orgami.app.write;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.CarryOver;
import orgami.engine.operations.ArchiveInFile;
import orgami.engine.operations.Archiving;
import orgami.engine.operations.DeleteSubtree;
import orgami.engine.operations.InTurn;
import orgami.engine.operations.MovedSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Refile;
import orgami.engine.operations.RefileAdd;
import orgami.engine.operations.RefilePlace;
import orgami.engine.operations.RefileRemove;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.Unchanged;
import orgami.engine.settings.OrgFile;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;
import orgami.store.WriteRequest;

/**
 * The changes that put entries elsewhere, with those they contain, as the {@link Part}s of one
 * command.
 *
 * <p>Everywhere, no entry is in another one: {@link #outermost} sees to it. The entries of a file
 * keep their order where they go, and go away from the last one to the first, so that none has
 * moved when its turn comes.
 */
public final class StructureChanges {
  /** Org writes them again when what is under the title changes. */
  private static final Pattern COOKIE = Pattern.compile("\\[\\d*(?:/\\d*|%)]");

  private StructureChanges() {}

  /** In which order the entries of a file change. */
  public enum Order {
    FROM_THE_START,
    FROM_THE_END
  }

  /**
   * What archives entries.
   *
   * @param creates the files that do not exist yet, which no undo takes back
   */
  public record Filing(List<Part> parts, List<Path> creates) {}

  /**
   * Returns the entries that are in no other one of them, each once: the others go with them. The
   * files are in the order in which they come first, the entries in that of their file.
   */
  public static List<SelectedEntry> outermost(Collection<EntryInfo> entries) {
    Set<EntryInfo> all = Collections.newSetFromMap(new IdentityHashMap<>());
    all.addAll(entries);
    Map<Path, List<EntryInfo>> files = new LinkedHashMap<>();
    for (EntryInfo entry : all.size() == entries.size() ? entries : ordered(entries, all)) {
      if (!isWithin(entry.parent(), all)) {
        files.computeIfAbsent(entry.file().path(), _ -> new ArrayList<>()).add(entry);
      }
    }
    return files.values().stream()
        .flatMap(file ->
            file.stream()
                .sorted(Comparator.comparingInt(entry -> entry.entry().span().start()))
                .map(SelectedEntry::new))
        .toList();
  }

  private static List<EntryInfo> ordered(Collection<EntryInfo> entries, Set<EntryInfo> once) {
    Set<EntryInfo> left = Collections.newSetFromMap(new IdentityHashMap<>());
    left.addAll(once);
    return entries.stream().filter(left::remove).toList();
  }

  /** Whether an entry is one of some, or in one of them. */
  public static boolean isWithin(Optional<EntryInfo> entry, Set<EntryInfo> containers) {
    for (Optional<EntryInfo> at = entry; at.isPresent(); at = at.get().parent()) {
      if (containers.contains(at.get())) {
        return true;
      }
    }
    return false;
  }

  private static Map<Path, List<SelectedEntry>> byFile(List<SelectedEntry> entries) {
    Map<Path, List<SelectedEntry>> files = new LinkedHashMap<>();
    entries.forEach(
        entry -> files.computeIfAbsent(entry.path(), _ -> new ArrayList<>()).add(entry));
    return files;
  }

  // --- In their place --------------------------------------------------------

  /** Does the same to each entry, without moving any that is not in its turn. */
  public static List<Part> each(
      List<SelectedEntry> entries, Function<SelectedEntry, Operation> operation, Order order) {
    List<Part> parts = new ArrayList<>();
    byFile(entries)
        .forEach((file, inFile) -> {
          List<InTurn.Step> steps =
              inFile.stream()
                  .map(entry ->
                      new InTurn.Step(Optional.of(entry.reference(false)), operation.apply(entry)))
                  .toList();
          List<InTurn.Step> ordered = order == Order.FROM_THE_END ? steps.reversed() : steps;
          parts.add(
              new Part(
                  file,
                  inFile.size(),
                  Optional.empty(),
                  (requests, _) -> List.of(request(requests, file, ordered))));
        });
    return parts;
  }

  /**
   * Returns the changes of entries of one file, each made in its turn, as one part. No entry goes
   * away, and those above come first: see {@link InTurn}.
   *
   * @param steps in the order of the text
   */
  static Part part(List<EachEntry.Answered> steps) {
    Path file = steps.getFirst().entry().path();
    return new Part(
        file, steps.size(), Optional.empty(), (requests, _) -> List.of(request(requests, steps)));
  }

  static WriteRequest request(OperationRequests requests, List<EachEntry.Answered> steps) {
    Path file = steps.getFirst().entry().path();
    List<InTurn.Step> inTurn =
        steps.stream()
            .map(step ->
                new InTurn.Step(
                    Optional.of(step.entry().reference(Change.changesIdentifier(step.operation()))),
                    step.operation()))
            .toList();
    return steps.size() == 1
        ? request(requests, file, inTurn)
        : requests.onFile(new InTurn(kind(steps), inTurn), file);
  }

  /** Returns the name of most of the changes, that of the first ones if several are as many. */
  static String kind(List<EachEntry.Answered> steps) {
    Map<String, Integer> names = new LinkedHashMap<>();
    steps.forEach(step -> names.merge(step.operation().name(), 1, Integer::sum));
    int most = Collections.max(names.values());
    return names.entrySet().stream()
        .filter(name -> name.getValue() == most)
        .findFirst()
        .orElseThrow()
        .getKey();
  }

  /** Deletes entries that are what the user has seen, those that they contain included. */
  public static List<Part> delete(List<SelectedEntry> entries) {
    return each(
        entries, entry -> new Unchanged(subtree(entry), new DeleteSubtree()), Order.FROM_THE_END);
  }

  /** One change keeps to its entry, which the store then checks. */
  private static WriteRequest request(
      OperationRequests requests, Path file, List<InTurn.Step> steps) {
    InTurn.Step first = steps.getFirst();
    if (steps.size() > 1) {
      return requests.onFile(new InTurn(steps), file);
    }
    return first
        .entry()
        .map(entry -> requests.onEntry(first.operation(), file, entry))
        .orElseGet(() -> requests.onFile(first.operation(), file));
  }

  private static MovedSubtree subtree(SelectedEntry entry) {
    return MovedSubtree.of(entry.file(), entry.index());
  }

  // --- Under another heading -------------------------------------------------

  /**
   * Where entries are refiled to.
   *
   * @param file the one that takes them, as it is displayed
   * @param heading in none of the entries; empty for the first level of the file
   */
  public record Destination(OrgFile file, Optional<SelectedEntry> heading) {
    public static Destination under(SelectedEntry heading) {
      return new Destination(heading.file(), Optional.of(heading));
    }

    public static Destination topOf(OrgFile file) {
      return new Destination(file, Optional.empty());
    }

    public Path path() {
      return file.path();
    }

    /** Describes the kind only. */
    @Override
    public String toString() {
      return "Destination[heading=" + heading.isPresent() + "]";
    }
  }

  /** Returns the entries that are not at the first level of a file, where Org puts them last. */
  public static List<SelectedEntry> notAtTopOf(Path file, List<SelectedEntry> entries) {
    return entries.stream()
        .filter(entry ->
            !entry.path().equals(file)
                || entry.info().parent().isPresent()
                || entry.info().entry().level() > 1)
        .toList();
  }

  /**
   * Moves entries under a heading or to the first level of a file, after the entries that are there
   * or before them, as {@code org-refile} does. The text is what the same commands write one after
   * the other.
   *
   * <p>Those of other files come first, one file after the other, then those of the file of the
   * destination. To the first place they go from the last one to the first one, so that they are in
   * the order that they had.
   *
   * @param destination a heading in none of the entries, or a file
   * @param note the same for each
   */
  public static List<Part> refile(
      List<SelectedEntry> entries, Destination destination, RefileRules rules, NoteInput note) {
    Path to = destination.path();
    boolean first = rules.place() == RefilePlace.FIRST;
    Optional<SelectedEntry> heading = destination.heading();
    Map<Path, List<SelectedEntry>> files = byFile(first ? entries.reversed() : entries);
    List<SelectedEntry> own = Optional.ofNullable(files.remove(to)).orElse(List.of());
    List<Part> parts = new ArrayList<>();
    int added = 0;
    for (Map.Entry<Path, List<SelectedEntry>> file : files.entrySet()) {
      List<SelectedEntry> moved = file.getValue();
      List<SelectedEntry> removed = first ? moved : moved.reversed();
      parts.add(
          new Part(
              file.getKey(),
              moved.size(),
              Optional.empty(),
              (requests, written) -> {
                Optional<EntryRef> under = heading.map(one -> now(one, one.index(), written));
                return List.of(
                    request(
                        requests,
                        to,
                        moved.stream()
                            .map(entry ->
                                new InTurn.Step(under, adding(entry, destination, rules, note)))
                            .toList()),
                    request(
                        requests,
                        file.getKey(),
                        removed.stream()
                            .map(entry ->
                                new InTurn.Step(
                                    Optional.of(entry.reference(false)),
                                    new RefileRemove(subtree(entry))))
                            .toList()));
              }));
      added += moved.stream().mapToInt(StructureChanges::size).sum();
    }
    if (!own.isEmpty()) {
      int before = added;
      // Before this entry nothing is added. A first entry without a heading above may move or not;
      // it is then found by what it is.
      int place =
          first
              ? heading.map(SelectedEntry::index).orElse(0) + 1
              : heading.map(one -> one.index() + size(one)).orElse(Integer.MAX_VALUE);
      parts.add(
          new Part(
              to,
              own.size(),
              Optional.empty(),
              (requests, written) -> {
                Operation refile =
                    new Refile(
                        heading.map(one -> now(one, one.index(), written)),
                        rules.place(),
                        rules.log(),
                        note);
                int shift = written.containsKey(to) ? before : 0;
                return List.of(
                    request(
                        requests,
                        to,
                        own.stream()
                            .map(entry -> {
                              int index = entry.index();
                              return new InTurn.Step(
                                  Optional.of(
                                      now(entry, index < place ? index : index + shift, written)),
                                  refile);
                            })
                            .toList()));
              }));
    }
    return parts;
  }

  /**
   * Moves tasks of earlier notes to the note of today, as {@link CarryOver} says. If the file of
   * the note does not exist, the first part creates it, and an undo leaves it as it was created.
   */
  public static List<Part> carryOver(CarryOver command) {
    return command.steps().stream()
        .map(step ->
            new Part(
                step.file(),
                step.entries(),
                Optional.empty(),
                step.createsNote(),
                (requests, written) ->
                    step.writes(written.keySet()).stream()
                        .map(write -> write.request(requests))
                        .toList()))
        .toList();
  }

  /** Returns the first half of a move to another file, to ask what it wants to know. */
  public static RefileAdd adding(
      SelectedEntry entry, Destination destination, RefileRules rules, NoteInput note) {
    return new RefileAdd(
        subtree(entry), destination.heading().isPresent(), rules.place(), rules.log(), note);
  }

  /**
   * Returns what finds an entry in a file that this command has written. Its title may have another
   * cookie since; anything else is not looked for in its place, and is then refused.
   *
   * @param index where it is now if nobody else wrote the file
   */
  private static EntryRef now(SelectedEntry entry, int index, Map<Path, Document> written) {
    Document document = written.get(entry.path());
    if (document != null
        && index < document.allEntries().size()
        && ownText(document, index).equals(ownText(entry.file().document(), entry.index()))) {
      return EntryRef.capture(document, index);
    }
    return entry.reference(false);
  }

  private static String ownText(Document document, int index) {
    String text = document.source().text(document.allEntries().get(index).ownSpan());
    int line = text.indexOf('\n') < 0 ? text.length() : text.indexOf('\n');
    return COOKIE.matcher(text.substring(0, line)).replaceAll("[]") + text.substring(line);
  }

  // --- In the archive --------------------------------------------------------

  /**
   * Archives entries where each, its file or the preferences say.
   *
   * @param home what {@code ~} stands for
   * @param exists whether there is a file
   */
  public static Filing archive(List<SelectedEntry> entries, Path home, Predicate<Path> exists) {
    List<Part> parts = new ArrayList<>();
    Set<Path> creates = new LinkedHashSet<>();
    List<Path> receiving = new ArrayList<>();
    for (Map.Entry<Path, List<SelectedEntry>> file : byFile(entries).entrySet()) {
      Map<Path, List<Archived>> archives = new LinkedHashMap<>();
      List<SelectedEntry> inFile = new ArrayList<>();
      List<Outcome.Finished> obstacles = new ArrayList<>();
      for (SelectedEntry entry : file.getValue()) {
        Operation within = new ArchiveInFile(home);
        Archiving archiving = Archiving.of(entry.file(), entry.index(), home);
        ClockChanges.obstacle(within, entry)
            .map(why -> new Outcome.Finished(within.name(), entry.path(), why, Optional.empty()))
            .ifPresent(obstacles::add);
        if (archiving instanceof Archiving.InTwoFiles files) {
          archives
              .computeIfAbsent(files.archive(), _ -> new ArrayList<>())
              .add(new Archived(entry, files));
        } else {
          // It is also what says why an entry cannot be archived.
          inFile.add(entry);
        }
      }
      List<Part> ofFile = new ArrayList<>();
      List<SelectedEntry> gone = new ArrayList<>();
      archives.forEach((archive, moved) -> {
        boolean there = exists.test(archive);
        if (!there) {
          creates.add(archive);
        }
        ofFile.add(intoArchive(file.getKey(), archive, there, moved, List.copyOf(gone), obstacles));
        moved.forEach(one -> gone.add(one.entry()));
      });
      if (!inFile.isEmpty()) {
        ofFile.add(
            new Part(
                file.getKey(),
                inFile.size(),
                obstacles.stream().findFirst(),
                (requests, written) ->
                    List.of(
                        request(
                            requests,
                            file.getKey(),
                            inFile.stream()
                                .map(entry ->
                                    new InTurn.Step(
                                        Optional.of(without(gone, entry, written)),
                                        new ArchiveInFile(home)))
                                .toList()))));
      }
      // What a file receives must not move what still has to leave it.
      if (receiving.contains(file.getKey())) {
        parts.addAll(0, ofFile);
      } else {
        parts.addAll(ofFile);
      }
      receiving.addAll(archives.keySet());
    }
    return new Filing(List.copyOf(parts), List.copyOf(creates));
  }

  private record Archived(SelectedEntry entry, Archiving.InTwoFiles files) {
    @Override
    public String toString() {
      return "Archived[" + entry + "]";
    }
  }

  private static Part intoArchive(
      Path file,
      Path archive,
      boolean exists,
      List<Archived> moved,
      List<SelectedEntry> gone,
      List<Outcome.Finished> obstacles) {
    return new Part(
        file,
        moved.size(),
        obstacles.stream().findFirst(),
        (requests, written) -> {
          boolean there = exists || written.containsKey(archive);
          List<InTurn.Step> add = new ArrayList<>();
          for (Archived one : moved) {
            // The first one brings the first line of the file.
            add.add(new InTurn.Step(Optional.empty(), one.files().add(there || !add.isEmpty())));
          }
          Operation adding = add.size() == 1 ? add.getFirst().operation() : new InTurn(add);
          return List.of(
              there ? requests.onFile(adding, archive) : requests.creating(adding, archive),
              request(
                  requests,
                  file,
                  moved.reversed().stream()
                      .map(one ->
                          new InTurn.Step(
                              Optional.of(without(gone, one.entry(), written)),
                              one.files().remove()))
                      .toList()));
        });
  }

  /** Returns what finds an entry once others of its file are gone. */
  private static EntryRef without(
      List<SelectedEntry> gone, SelectedEntry entry, Map<Path, Document> written) {
    int index = entry.index();
    int before =
        written.containsKey(entry.path())
            ? gone.stream()
                .filter(one -> one.index() < index)
                .mapToInt(StructureChanges::size)
                .sum()
            : 0;
    return now(entry, index - before, written);
  }

  // --- What the interface asks -----------------------------------------------

  /** Returns how many entries an entry contains, at any depth. */
  public static int contained(SelectedEntry entry) {
    return size(entry) - 1;
  }

  /** The entry and those it contains. */
  private static int size(SelectedEntry entry) {
    int index = entry.index();
    return end(entry.file().document().allEntries(), index) - index;
  }

  /** Whether two entries, and those they contain, have the same text. */
  public static boolean isSameText(SelectedEntry one, SelectedEntry other) {
    return subtree(one).equals(subtree(other));
  }

  /**
   * Neighbours of one level, one after the other in their file.
   *
   * @param all every entry of the file
   * @param first the place of the first one
   * @param end the place after the last one, and after those it contains
   */
  public record Run(List<Entry> all, int first, int end) {
    /** Returns the run that some entries are; nothing if they are elsewhere or apart. */
    public static Optional<Run> of(Collection<EntryInfo> entries) {
      if (entries.isEmpty()) {
        return Optional.empty();
      }
      EntryInfo any = entries.iterator().next();
      if (entries.stream().anyMatch(entry -> entry.file() != any.file())) {
        return Optional.empty();
      }
      Set<Entry> wanted = Collections.newSetFromMap(new IdentityHashMap<>());
      entries.forEach(entry -> wanted.add(entry.entry()));
      List<Entry> all = any.file().document().allEntries();
      int first = 0;
      while (!wanted.contains(all.get(first))) {
        first++;
      }
      int level = all.get(first).level();
      int end = first;
      int found = 0;
      for (; end < all.size() && all.get(end).level() >= level; end++) {
        if (wanted.contains(all.get(end))) {
          found++;
        } else if (all.get(end).level() == level) {
          break;
        }
      }
      return found == wanted.size() ? Optional.of(new Run(all, first, end)) : Optional.empty();
    }

    public int level() {
      return all.get(first).level();
    }

    /**
     * Returns by how many places the run moves when it goes past the next entry of its level, or
     * the previous one; 0 if there is none.
     */
    public int step(boolean next) {
      if (next) {
        return end < all.size() && all.get(end).level() == level()
            ? StructureChanges.end(all, end) - end
            : 0;
      }
      int previous = first - 1;
      while (previous >= 0 && all.get(previous).level() > level()) {
        previous--;
      }
      return previous >= 0 && all.get(previous).level() == level() ? previous - first : 0;
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Run[" + first + ", " + end + "]";
    }
  }

  /** Returns the place after the last entry that one contains. */
  private static int end(List<Entry> all, int entry) {
    int end = entry + 1;
    while (end < all.size() && all.get(end).level() > all.get(entry).level()) {
      end++;
    }
    return end;
  }
}
