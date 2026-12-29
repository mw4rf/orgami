package orgami.engine.operations;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;
import orgami.store.GateFailure;
import orgami.store.MemoryDrive;
import orgami.store.PairResult;
import orgami.store.Refusal;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * What {@link OperationFuzzer} looks for in a file as a whole: the changes of several entries that
 * are one, those that are only made on what was seen, and the writes of the store with their undo.
 */
final class FileChecks {
  /**
   * What became of one check.
   *
   * @param outcome what to count, without anything of the file
   * @param broken the property that does not hold
   */
  record Verdict(String outcome, Optional<String> broken) {
    static Verdict holds(String outcome) {
      return new Verdict(outcome, Optional.empty());
    }

    static Verdict broken(String property) {
      return new Verdict("Broken", Optional.of(property));
    }
  }

  /** Looks at one file. */
  interface FileCheck {
    Verdict check(Random random, OrgFile file, Preferences preferences);
  }

  /**
   * @param name what a finding is called
   */
  record Named(String name, List<FileCheck> samples) {}

  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Path HOME = Path.of("/home/someone");
  private static final int GONE = -1;
  private static final Pattern LONE_NEWLINE = Pattern.compile("(?<!\r)\n");

  static final List<Named> ALL =
      List.of(
          new Named("InTurn", Arrays.stream(Kind.values()).map(FileChecks::inTurn).toList()),
          new Named("Unchanged", List.of(FileChecks::unchanged)),
          new Named("Written", List.of(FileChecks::writtenAndUndone)),
          new Named("Pair", List.of(FileChecks::pairWrittenAndUndone)));

  private FileChecks() {}

  // --- Several entries -------------------------------------------------------

  /** Each kind of step that the commands of the window make. */
  private enum Kind {
    DELETE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new Unchanged(MovedSubtree.of(file, entry), new DeleteSubtree());
      }
    },
    REFILE_REMOVE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new RefileRemove(MovedSubtree.of(file, entry));
      }
    },
    ARCHIVE_REMOVE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new RemoveArchived(
            file.document().source().text(SubtreeRemoval.span(file.document(), entry)));
      }
    },
    TAG {
      @Override
      Operation of(OrgFile file, int entry) {
        return new ToggleArchiveTag();
      }
    },
    ARCHIVE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new ArchiveInFile(HOME, ArchiveRules.DEFAULTS);
      }
    },
    PROMOTE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new Promote(true);
      }
    },
    DEMOTE {
      @Override
      Operation of(OrgFile file, int entry) {
        return new Demote(true);
      }
    },
    MOVE_UP {
      @Override
      Operation of(OrgFile file, int entry) {
        return new MoveSubtree(-1);
      }
    },
    MOVE_DOWN {
      @Override
      Operation of(OrgFile file, int entry) {
        return new MoveSubtree(1);
      }
    },
    /** All under one heading, which {@link #inTurn} chooses. */
    REFILE {
      @Override
      Operation of(OrgFile file, int entry) {
        return under(file, entry, new NoteInput.Unasked());
      }
    };

    abstract Operation of(OrgFile file, int entry);
  }

  private static Operation under(OrgFile file, int heading, NoteInput note) {
    return new Refile(
        Optional.of(EntryRef.capture(file.document(), heading)),
        RefilePlace.LAST,
        LogMode.NONE,
        note);
  }

  /**
   * In any order, the bytes are those of the operations made one after the other, each through the
   * gate and on the text read again; or nothing is written.
   */
  private static FileCheck inTurn(Kind kind) {
    return (random, file, preferences) -> {
      int count = file.document().allEntries().size();
      if (count < 2) {
        return Verdict.holds("TooFew");
      }
      List<Integer> chosen = new ArrayList<>(IntStream.range(0, count).boxed().toList());
      Collections.shuffle(chosen, random);
      chosen = new ArrayList<>(chosen.subList(0, Math.min(count, 2 + random.nextInt(4))));
      switch (random.nextInt(4)) {
        case 0 -> Collections.sort(chosen);
        case 1 -> chosen.sort(Collections.reverseOrder());
        default -> {}
      }
      return inTurn(kind, file, chosen, random.nextInt(count), preferences);
    };
  }

  private static Verdict inTurn(
      Kind kind, OrgFile file, List<Integer> chosen, int heading, Preferences preferences) {
    NoteInput note = new NoteInput.Unasked();
    Operation together = inTurn(kind, file, chosen, heading, note);
    if (Harness.run(together, file, -1, preferences, NOW)
        instanceof Harness.Result.Unwritten(Outcome.NeedsInput _)) {
      note = new NoteInput.Text("Why.");
      together = inTurn(kind, file, chosen, heading, note);
    }
    return switch (Harness.run(together, file, -1, preferences, NOW)) {
      case Harness.Result.Unwritten(Outcome.NoChange _) -> Verdict.holds("NoChange");
      case Harness.Result.Unwritten(Outcome.Refused(var reason, _)) ->
          Verdict.holds(reason.toString());
      case Harness.Result.Unwritten(Outcome other) ->
          Verdict.holds(other.getClass().getSimpleName());
      // The first changes may leave a file without the carriage return that made its endings
      // mixed, which one change of all of them cannot show. Nothing is written.
      case Harness.Result.Stopped(var failures) ->
          isMixed(file.document().text())
                  && failures.stream()
                      .allMatch(one -> one.reason() == GateFailure.Reason.LINE_ENDING_OF_LINE)
              ? Verdict.holds("MixedLineEndings")
              : Verdict.broken("the gate refuses " + failures.getFirst().reason());
      case Harness.Result.Written(var after, var plan) ->
          Harness.keepsTheRest(file.document().source(), after, plan)
              ? compare(kind, file, chosen, heading, note, preferences, after.text())
              : Verdict.broken("text outside the regions has changed");
    };
  }

  private static InTurn inTurn(
      Kind kind, OrgFile file, List<Integer> chosen, int heading, NoteInput note) {
    return new InTurn(
        chosen.stream()
            .map(entry ->
                new InTurn.Step(
                    Optional.of(EntryRef.capture(file.document(), entry)),
                    kind == Kind.REFILE ? under(file, heading, note) : kind.of(file, entry)))
            .toList());
  }

  /** Compares a text with that after each step made alone. */
  private static Verdict compare(
      Kind kind,
      OrgFile file,
      List<Integer> chosen,
      int heading,
      NoteInput note,
      Preferences preferences,
      String together) {
    int[] places = IntStream.range(0, file.document().allEntries().size()).toArray();
    OrgFile now = file;
    boolean sameKeywords = true;
    for (int entry : chosen) {
      int place = places[entry];
      if (place == GONE || kind == Kind.REFILE && places[heading] == GONE) {
        return Verdict.broken("written, but an entry is gone before its turn");
      }
      Operation operation =
          kind == Kind.REFILE ? under(now, places[heading], note) : kind.of(file, entry);
      switch (Harness.run(operation, now, place, preferences, NOW)) {
        case Harness.Result.Written(var after, var plan) -> {
          int[] next = next(plan, now.document().allEntries().size());
          places = Arrays.stream(places).map(one -> one == GONE ? GONE : next[one]).toArray();
          now = Harness.file(preferences, after.text());
          sameKeywords &= now.settings().syntax().equals(file.settings().syntax());
        }
        case Harness.Result.Unwritten(Outcome.NoChange _) -> {}
        case Harness.Result.Unwritten _, Harness.Result.Stopped _ -> {
          return sameKeywords
              ? Verdict.broken("written, but not each in turn")
              : Verdict.holds("KeywordsChanged");
        }
      }
    }
    if (now.document().text().equals(together)) {
      return Verdict.holds("Planned " + kind);
    }
    // A keyword line that goes with an entry: those that follow are read as before.
    return sameKeywords
        ? Verdict.broken("not what each writes in turn")
        : Verdict.holds("KeywordsChanged");
  }

  /** Where a change that has passed the gate leaves each entry. */
  private static int[] next(EditPlan plan, int count) {
    int[] places = new int[count];
    Arrays.fill(places, GONE);
    List<StructuralDelta.Slot> slots = plan.expectedDelta().slots(count);
    for (int i = 0; i < slots.size(); i++) {
      OptionalInt origin = slots.get(i).origin();
      if (origin.isPresent()) {
        places[origin.getAsInt()] = i;
      }
    }
    return places;
  }

  // --- What was seen ---------------------------------------------------------

  /** A line is written somewhere after an entry was seen: if it is under it, nothing is done. */
  private static Verdict unchanged(Random random, OrgFile file, Preferences preferences) {
    List<Entry> entries = file.document().allEntries();
    if (entries.isEmpty()) {
      return Verdict.holds("TooFew");
    }
    int entry = random.nextInt(entries.size());
    Operation bare = random.nextBoolean() ? new DeleteSubtree() : new ToggleArchiveTag();
    Operation operation = new Unchanged(MovedSubtree.of(file, entry), bare);
    if (!same(operation, bare, file, entry, preferences)) {
      return Verdict.broken("not what the operation does on what was seen");
    }

    String text = file.document().text();
    int start = entries.get(entry).span().start();
    int end = entries.get(entry).span().end();
    int at = text.indexOf('\n', random.nextInt(text.length())) + 1;
    if (at <= start || at == end) {
      return Verdict.holds("Seen");
    }
    OrgFile changed =
        Harness.file(preferences, text.substring(0, at) + "Since." + text.substring(at));
    if (entry >= changed.document().allEntries().size()
        || changed.document().allEntries().get(entry).span().start() != start) {
      return Verdict.holds("Elsewhere");
    }
    if (at < end) {
      return Harness.run(operation, changed, entry, preferences, NOW)
                  instanceof Harness.Result.Unwritten(Outcome.Refused(var reason, int offset))
              && reason == orgami.engine.operations.Refusal.ENTRY_CONTENT_CHANGED
              && offset == start
          ? Verdict.holds("Refused")
          : Verdict.broken("done on what was not seen");
    }
    return changed.document().allEntries().get(entry).span().end() != end
            || same(operation, bare, changed, entry, preferences)
        ? Verdict.holds("After")
        : Verdict.broken("not what the operation does when something else has changed");
  }

  private static boolean same(
      Operation one, Operation other, OrgFile file, int entry, Preferences preferences) {
    return Harness.run(one, file, entry, preferences, NOW) instanceof Harness.Result.Written written
        ? Harness.run(other, file, entry, preferences, NOW)
                instanceof Harness.Result.Written expected
            && written.after().text().equals(expected.after().text())
        : !(Harness.run(other, file, entry, preferences, NOW) instanceof Harness.Result.Written);
  }

  // --- Through the store -----------------------------------------------------

  private static MemoryDrive drive(Map<String, String> files, Preferences preferences) {
    return new MemoryDrive(
        files,
        new WorkspaceSettings(
            List.of(MemoryDrive.ORG),
            List.of("**/*.org"),
            List.of(),
            List.of("**/*.org_archive"),
            4L << 20),
        new SettingsReader(preferences)::syntax);
  }

  private static OperationRequests requests(Preferences preferences) {
    return new OperationRequests(
        preferences, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
  }

  /** The store writes what the operation gives, and Undo returns the first bytes. */
  private static Verdict writtenAndUndone(Random random, OrgFile file, Preferences preferences) {
    int count = file.document().allEntries().size();
    if (count == 0) {
      return Verdict.holds("TooFew");
    }
    int entry = random.nextInt(count);
    List<FeatureCases.Sample> samples = OperationRegistry.SAMPLES;
    Operation operation = samples.get(random.nextInt(samples.size())).of(random, file, entry);
    Path path = MemoryDrive.ORG.resolve("a.org");
    WriteRequest request =
        requests(preferences)
            .onEntry(operation, path, EntryRef.captureByContent(file.document(), entry));
    String before = file.document().text();
    MemoryDrive drive = drive(Map.of("a.org", before), preferences);
    WriteResult result = drive.coordinator().submit(request).join();
    String after = drive.texts().get("a.org");
    if (!(result instanceof WriteResult.Written written)) {
      return after.equals(before) && drive.texts().size() == 1
          ? Verdict.holds(why(result))
          : Verdict.broken("refused, but the file has changed");
    }
    OrgFile named = Harness.file(preferences, path, before);
    if (!(Harness.run(operation, named, entry, preferences, NOW)
            instanceof Harness.Result.Written expected)
        || !expected.after().text().equals(after)) {
      return Verdict.broken("not what the operation gives");
    }
    return switch (drive.coordinator().undo(written.undo()).join()) {
      case WriteResult.Written _ ->
          drive.texts().equals(Map.of("a.org", before))
              ? Verdict.holds("Undone")
              : Verdict.broken("undo does not return the first bytes");
      case WriteResult.Refused refused when mixes(refused, before) ->
          drive.texts().equals(Map.of("a.org", after))
              ? Verdict.holds("NotUndone")
              : Verdict.broken("refused to undo, but the file has changed");
      case WriteResult other -> Verdict.broken("not undone: " + why(other));
    };
  }

  /**
   * Whether an undo is refused because it would bring mixed line endings back (plan/SAFETY.md §8).
   */
  private static boolean mixes(WriteResult.Refused refused, String before) {
    return refused.reasons().stream().allMatch(Refusal.ByGate.class::isInstance) && isMixed(before);
  }

  /** Whether the lines end in several ways, or have a carriage return that ends none. */
  private static boolean isMixed(String text) {
    return text.contains("\r") && LONE_NEWLINE.matcher(text).find();
  }

  /** Names of classes and keys only. */
  private static String why(WriteResult result) {
    return result instanceof WriteResult.Refused(List<Refusal> reasons)
        ? reasons.stream()
            .map(reason ->
                switch (reason) {
                  case Refusal.ByGate(var failure) -> failure.reason().toString();
                  case Refusal.ByOperation(String key) -> key;
                  default -> reason.getClass().getSimpleName();
                })
            .distinct()
            .toList()
            .toString()
        : result.getClass().getSimpleName();
  }

  /**
   * An entry goes to another file, under a heading: both files are written or none is, and Undo
   * returns the first bytes of both.
   */
  private static Verdict pairWrittenAndUndone(
      Random random, OrgFile file, Preferences preferences) {
    int count = file.document().allEntries().size();
    if (count == 0) {
      return Verdict.holds("TooFew");
    }
    int entry = random.nextInt(count);
    String other = FuzzedFiles.input(random.nextLong()).text();
    Document receiving = Harness.file(preferences, other).document();
    if (receiving.allEntries().isEmpty()) {
      return Verdict.holds("TooFew");
    }
    int heading = random.nextInt(receiving.allEntries().size());
    MovedSubtree moved = MovedSubtree.of(file, entry);
    OperationRequests requests = requests(preferences);
    Operation adding = adding(moved, new NoteInput.Unasked());
    if (requests
        .question(adding, Harness.file(preferences, other), OptionalInt.of(heading))
        .isPresent()) {
      adding = adding(moved, new NoteInput.Text("Why."));
    }
    WriteRequest add =
        requests.onEntry(
            adding, MemoryDrive.ORG.resolve("b.org"), EntryRef.capture(receiving, heading));
    WriteRequest remove =
        requests.onEntry(
            new RefileRemove(moved),
            MemoryDrive.ORG.resolve("a.org"),
            EntryRef.capture(file.document(), entry));
    Map<String, String> before = Map.of("a.org", file.document().text(), "b.org", other);
    MemoryDrive drive = drive(before, preferences);
    return switch (drive.coordinator().submitPair(add, remove).join()) {
      case PairResult.NothingDone(_, WriteResult result) ->
          drive.texts().equals(before)
              ? Verdict.holds(why(result))
              : Verdict.broken("nothing done, but a file has changed");
      case PairResult.HalfDone _ -> Verdict.broken("half done on a drive without fault");
      case PairResult.Done(var added, var removed) -> undone(drive, added, removed, before);
    };
  }

  private static Operation adding(MovedSubtree moved, NoteInput note) {
    return new RefileAdd(moved, true, RefilePlace.LAST, LogMode.NONE, note);
  }

  private static Verdict undone(
      MemoryDrive drive,
      WriteResult.Written added,
      WriteResult.Written removed,
      Map<String, String> before) {
    Map<String, String> after = drive.texts();
    return switch (drive.coordinator().undoPair(added.undo(), removed.undo()).join()) {
      case PairResult.Done _ ->
          drive.texts().equals(before)
              ? Verdict.holds("Undone")
              : Verdict.broken("undo does not return the first bytes");
      case PairResult.NothingDone(PairResult.Member cause, WriteResult.Refused refused)
          when mixes(refused, before.get(cause == PairResult.Member.FIRST ? "a.org" : "b.org")) ->
          drive.texts().equals(after)
              ? Verdict.holds("NotUndone")
              : Verdict.broken("refused to undo, but a file has changed");
      case PairResult.NothingDone(_, WriteResult result) ->
          Verdict.broken("not undone: " + why(result));
      case PairResult.HalfDone _ -> Verdict.broken("half undone on a drive without fault");
    };
  }
}
