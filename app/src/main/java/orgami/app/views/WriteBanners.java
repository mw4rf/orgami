package orgami.app.views;

import static orgami.engine.operations.Refusal.NAME_NOT_PORTABLE;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.Banner;
import orgami.app.model.Banner.Subject;
import orgami.app.model.Banner.Tone;
import orgami.app.model.DiffRows;
import orgami.app.write.Concern;
import orgami.app.write.EachEntry.Left;
import orgami.app.write.Outcome;
import orgami.app.write.Outcome.Finished;
import orgami.app.write.SelectedEntry;
import orgami.store.Assessment;
import orgami.store.EntryRef;
import orgami.store.GateFailure;
import orgami.store.GateVerdict;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/**
 * Says what became of a change when it is not simply what the user asked for. A write without any
 * remark says nothing: the change is in sight.
 */
public final class WriteBanners {
  /** How many entries are named, and how many reasons. */
  private static final int NAMED = 3;

  private final Messages messages;
  private final Function<Path, String> names;
  private final BiConsumer<Finished, Concern> overriding;

  /**
   * @param names what the window calls a file, which no other file is called
   * @param overriding writes what the policy has refused, when the user decides so
   */
  public WriteBanners(
      Messages messages, Function<Path, String> names, BiConsumer<Finished, Concern> overriding) {
    this.messages = messages;
    this.names = names;
    this.overriding = overriding;
  }

  /**
   * Returns what to tell; nothing if all is well.
   *
   * @param concern what was asked for
   */
  public Optional<Banner> of(Outcome outcome, Concern concern) {
    return switch (outcome) {
      case Outcome.GivenUp _ -> Optional.empty();
      case Outcome.Blocked(Path file, Outcome.Obstacle obstacle) ->
          Optional.of(refusal(file, text(obstacle), concern, List.of()));
      case Outcome.Rehearsed(_, Path file, Preview preview) -> rehearsed(file, preview, concern);
      case Finished finished -> finished(finished, concern);
    };
  }

  /** Does the same for a change of a file that is for no entry of it. */
  public Optional<Banner> of(Outcome outcome) {
    return of(
        outcome, Concern.ofFile(outcome instanceof Finished finished ? finished.operation() : ""));
  }

  /** Says that a change was not even asked for. */
  public Banner refused(Path file, String reason, Concern concern) {
    return refusal(file, reason, concern, List.of());
  }

  /** Returns why something was not done, or is not certain, in words. */
  public String reason(Outcome outcome) {
    return of(outcome).map(Banner::text).orElse("");
  }

  /**
   * Returns why nothing of a command was written: one line for each file, if there are several.
   *
   * @param concern what was asked for
   * @param overridable whether the user may decide otherwise for all of them
   */
  public Optional<Banner> notMade(List<Outcome> causes, Concern concern, boolean overridable) {
    List<Banner> banners = causes.stream().flatMap(cause -> of(cause, concern).stream()).toList();
    if (banners.size() < 2
        || banners.stream().map(banner -> banner.subject().file()).distinct().count() == 1) {
      return banners.stream()
          .findFirst()
          .map(banner -> overridable ? banner : withoutActions(banner));
    }
    String reasons =
        banners.stream()
            .map(banner ->
                messages.text(
                    "write.file-reason",
                    banner.subject().file().map(names).orElse(""),
                    banner.text()))
            .distinct()
            .collect(Collectors.joining("\n"));
    return Optional.of(
        new Banner(
            Tone.REFUSAL,
            new Subject(Subject.Kind.SEVERAL_ENTRIES, Optional.empty(), reasons, concern),
            messages.text("write.none.title"),
            about(concern),
            reasons,
            overridable ? List.of(anyway((Finished) causes.getFirst(), concern)) : List.of()));
  }

  /**
   * Returns what to tell of one of several entries that was left as it was.
   *
   * @param concern for that entry alone
   * @param again tries it again, against the advice of the policy if that is what refused it
   */
  public Optional<Banner> left(Left left, Concern concern, Runnable again) {
    return of(left.why(), concern)
        .map(banner ->
            new Banner(
                banner.tone(),
                banner.subject(),
                banner.title(),
                banner.about(),
                banner.text(),
                banner.tone() == Tone.REFUSAL
                    ? List.of(
                        new Banner.Action(
                            messages.text(left.isOverridable() ? "write.anyway" : "several.again"),
                            again,
                            true))
                    : List.of()));
  }

  /** Returns why some entries were left as they were: those of one reason are named together. */
  public String reasons(List<Banner> each) {
    return reasons(
        each,
        each.stream().map(one -> one.subject().concern().entries().getFirst().entry()).toList());
  }

  /**
   * @param entries what each banner is about
   */
  public String reasons(List<Banner> each, List<SelectedEntry> entries) {
    Map<String, List<SelectedEntry>> reasons = new LinkedHashMap<>();
    for (int i = 0; i < each.size(); i++) {
      reasons.computeIfAbsent(each.get(i).text(), _ -> new ArrayList<>()).add(entries.get(i));
    }
    List<String> lines =
        reasons.entrySet().stream()
            .limit(NAMED)
            .map(reason ->
                messages.text(
                    "write.file-reason", titles(reason.getValue(), ", "), reason.getKey()))
            .collect(Collectors.toCollection(ArrayList::new));
    int others = reasons.values().stream().skip(NAMED).mapToInt(List::size).sum();
    if (others > 0) {
      lines.add(messages.count("structure.others", others));
    }
    return String.join("\n", lines);
  }

  /** Returns the titles of the first entries, and how many others there are. */
  public String titles(List<SelectedEntry> entries, String between) {
    String titles =
        entries.stream()
            .limit(NAMED)
            .map(entry -> entry.info().title())
            .map(title -> title.isBlank() ? messages.text("clock.untitled") : title)
            .collect(Collectors.joining(between));
    return entries.size() <= NAMED
        ? titles
        : titles
            + (between.isBlank() ? between : " ")
            + messages.count("structure.others", entries.size() - NAMED);
  }

  private static Banner withoutActions(Banner banner) {
    return new Banner(
        banner.tone(), banner.subject(), banner.title(), banner.about(), banner.text(), List.of());
  }

  /** Returns the title of the first entry, how many others there are, and what was asked for. */
  public String about(Concern concern) {
    if (concern.entries().isEmpty()) {
      return "";
    }
    String title = concern.entries().getFirst().entry().info().title();
    String named = title.isBlank() ? messages.text("clock.untitled") : title;
    int others = concern.entries().size() - 1;
    return messages.text(
        "banner.about",
        others == 0 ? named : named + " " + messages.count("structure.others", others),
        WriteTexts.operation(concern.operation(), messages));
  }

  private Banner.Action anyway(Finished refused, Concern concern) {
    return new Banner.Action(
        messages.text("write.anyway"), () -> overriding.accept(refused, concern));
  }

  private Optional<Banner> finished(Finished finished, Concern concern) {
    Path file = finished.file();
    return switch (finished.result()) {
      case WriteResult.Written(_, _, List<WritePolicy.Reason> warnings) ->
          warnings.isEmpty()
              ? Optional.empty()
              : Optional.of(
                  new Banner(
                      Tone.WARNING,
                      Subject.of(Subject.Kind.WRITE, file),
                      messages.text("write.warning.title", names.apply(file)),
                      warnings.stream()
                          .map(this::text)
                          .distinct()
                          .collect(Collectors.joining("\n")),
                      List.of()));
      case WriteResult.NoChange _ -> Optional.empty();
      case WriteResult.Refused(List<Refusal> reasons) ->
          Optional.of(
              refusal(
                  file,
                  reasons.stream()
                      .map(reason -> text(file, reason))
                      .distinct()
                      .collect(Collectors.joining("\n")),
                  concern,
                  finished.overriding().isEmpty()
                      ? List.of()
                      : List.of(anyway(finished, concern))));
      case WriteResult.ChangedOnDisk(var snapshot) ->
          Optional.of(
              refusal(
                  file,
                  messages.text(
                      snapshot.isPresent() ? "write.changed-on-disk" : "write.gone-or-changing"),
                  concern,
                  List.of()));
      case WriteResult.ReplacedNotConfirmed open -> Optional.of(unconfirmed(file, open, concern));
      case WriteResult.RecoveryPending(String detail) ->
          Optional.of(
              refusal(file, messages.text("write.recovery-pending", detail), concern, List.of()));
    };
  }

  private Banner unconfirmed(Path file, WriteResult.ReplacedNotConfirmed open, Concern concern) {
    String text =
        messages.text("write.unconfirmed.step." + kebab(open.step()), open.detail())
            + " "
            + messages.text("write.unconfirmed.holds." + kebab(open.holds()));
    return new Banner(
        Tone.UNCONFIRMED,
        Subject.ofReason(file, text, concern),
        messages.text("write.unconfirmed.title", names.apply(file)),
        about(concern),
        text,
        List.of());
  }

  private Banner refusal(Path file, String text, Concern concern, List<Banner.Action> actions) {
    return new Banner(
        Tone.REFUSAL,
        Subject.ofReason(file, text, concern),
        messages.text("write.refused.title", names.apply(file)),
        about(concern),
        text,
        actions);
  }

  /** A change that is possible is shown line by line elsewhere: see {@link #judgement}. */
  private Optional<Banner> rehearsed(Path file, Preview preview, Concern concern) {
    return switch (preview) {
      case Preview.Refused(List<Refusal> reasons) ->
          Optional.of(
              refusal(
                  file,
                  reasons.stream()
                      .map(reason -> text(file, reason))
                      .distinct()
                      .collect(Collectors.joining("\n")),
                  concern,
                  List.of()));
      case Preview.NoChange _ ->
          Optional.of(
              new Banner(
                  Tone.INFORMATION,
                  Subject.of(Subject.Kind.REHEARSAL, file),
                  messages.text("write.dry-run.title"),
                  messages.text("write.dry-run.same"),
                  List.of()));
      case Preview.Change _ -> Optional.empty();
    };
  }

  /** Says how many lines a change that was only tried would add and remove. */
  public String lines(Path file, Preview.Change change) {
    DiffRows rows = DiffRows.of(change.diff());
    return messages.text(
        "write.dry-run.lines",
        names.apply(file),
        messages.whole(rows.added()),
        messages.whole(rows.removed()));
  }

  /** Says whether a change that was only tried would be written now. */
  public String judgement(Preview.Change change) {
    if (change.verdict() instanceof GateVerdict.Refused(List<GateFailure> failures)) {
      return messages.text("write.reason.gate", failures.getFirst().reason());
    }
    return switch (change.policy().orElse(null)) {
      case WritePolicy.Answer.Warn(List<WritePolicy.Reason> reasons) ->
          messages.text("change.warned", words(reasons));
      case WritePolicy.Answer.Refuse(List<WritePolicy.Reason> reasons) ->
          messages.text("change.refused", words(reasons));
      case null, default -> messages.text("change.allowed");
    };
  }

  /** Returns what the policy has to say of a change that can be asked for; may be empty. */
  public String remark(Preview.Change change) {
    return switch (change.policy().orElse(null)) {
      case WritePolicy.Answer.Warn(List<WritePolicy.Reason> reasons) -> words(reasons);
      case WritePolicy.Answer.Refuse(List<WritePolicy.Reason> reasons) -> words(reasons);
      case null, default -> "";
    };
  }

  // --- Reasons ---------------------------------------------------------------

  public String text(Outcome.Obstacle obstacle) {
    return messages.text(
        switch (obstacle) {
          case INVALID_PREFERENCES -> "write.blocked.invalid-preferences";
          case DRY_RUN -> "write.blocked.dry-run";
          case CLOSED -> "write.blocked.closed";
          case SYNCHRONISING -> "write.blocked.synchronising";
        });
  }

  private String words(List<WritePolicy.Reason> reasons) {
    return reasons.stream().map(this::text).distinct().collect(Collectors.joining("\n"));
  }

  /** The same, but says what is wrong with the name of a file that cannot be made. */
  private String text(Path file, Refusal refusal) {
    boolean ofName =
        refusal == Refusal.Plain.FILE_NAME
            || refusal.equals(new Refusal.ByOperation(NAME_NOT_PORTABLE.key()));
    return Optional.of(file)
        .filter(_ -> ofName)
        .flatMap(named -> Phrases.ofName(named, messages))
        .map(why -> messages.text("write.reason.name", why))
        .orElseGet(() -> text(refusal));
  }

  /** Returns the words for a reason; one that is not known here is named. */
  public String text(Refusal refusal) {
    return switch (refusal) {
      case Refusal.Plain plain -> messages.text("write.reason." + kebab(plain));
      case Refusal.ReadOnlyFile(var reason) ->
          messages.text("write.reason.read-only") + " " + ReadOnlyTexts.text(reason, messages);
      case Refusal.WouldBeReadOnly(var reason) ->
          messages.text("write.reason.would-be-read-only")
              + " "
              + ReadOnlyTexts.text(reason, messages);
      case Refusal.EntryNotResolved(EntryRef.Resolution.Failure failure) ->
          messages.text("operation.entry-" + kebab(failure));
      case Refusal.ByOperation(String key) ->
          messages.find(key).orElseGet(() -> messages.text("write.reason.operation", key));
      case Refusal.ByPolicy(List<WritePolicy.Reason> reasons) ->
          reasons.stream().map(this::text).distinct().collect(Collectors.joining("\n"));
      case Refusal.PlanDoesNotFit _ ->
          messages.text("write.reason.gate", refusal.getClass().getSimpleName());
      case Refusal.ByGate(var failure) -> messages.text("write.reason.gate", failure.reason());
      case Refusal.WorkspaceReadOnly(_, String detail) ->
          messages.text("write.reason.workspace-read-only", detail);
      case Refusal.OtherInstance(OptionalLong process) ->
          messages.text(
              "write.reason.other-instance",
              process.isPresent() ? Long.toString(process.getAsLong()) : "?");
      case Refusal.WriteFailed(var step, String detail, Optional<Path> leftover) -> {
        List<String> texts = new ArrayList<>();
        texts.add(
            messages.text(
                step == Refusal.Step.FILE_IN_USE
                    ? "write.reason.file-in-use"
                    : "write.reason.write-failed",
                detail));
        leftover.ifPresent(path -> texts.add(messages.text("write.reason.leftover", path)));
        yield String.join(" ", texts);
      }
      case Refusal.Defect(String exception) -> messages.text("write.reason.defect", exception);
    };
  }

  private String text(WritePolicy.Reason reason) {
    if (reason.sign().orElse(null)
            instanceof Assessment.Locked(Path lock, Optional<Assessment.Holder> holder, _)
        && holder.isPresent()) {
      return messages.text(
          "policy.emacs.locked-by", holder.get().user(), holder.get().host(), lock);
    }
    String key = "policy." + reason.key();
    return messages.find(key).isPresent()
        ? messages.text(key, reason.detail())
        : messages.text("write.remark", reason.key(), reason.detail());
  }

  private static String kebab(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
