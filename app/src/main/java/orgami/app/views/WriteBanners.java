package orgami.app.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Banner.Tone;
import orgami.app.model.DiffRows;
import orgami.app.write.Outcome;
import orgami.app.write.Outcome.Finished;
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
  private final Messages messages;
  private final Consumer<Finished> overriding;

  /**
   * @param overriding writes what the policy has refused, when the user decides so
   */
  public WriteBanners(Messages messages, Consumer<Finished> overriding) {
    this.messages = messages;
    this.overriding = overriding;
  }

  /** Returns what to tell; nothing if all is well. */
  public Optional<Banner> of(Outcome outcome) {
    return switch (outcome) {
      case Outcome.GivenUp _ -> Optional.empty();
      case Outcome.Blocked(Path file, Outcome.Obstacle obstacle) ->
          Optional.of(refusal(file, text(obstacle), List.of()));
      case Outcome.Rehearsed(_, Path file, Preview preview) -> rehearsed(file, preview);
      case Finished finished -> finished(finished);
    };
  }

  /** Returns why something was not done, or is not certain, in words. */
  public String reason(Outcome outcome) {
    return of(outcome).map(Banner::text).orElse("");
  }

  /**
   * Returns why nothing of a command was written: one line for each file, if there are several.
   *
   * @param overridable whether the user may decide otherwise for all of them
   */
  public Optional<Banner> notMade(List<Outcome> causes, boolean overridable) {
    List<Banner> banners = causes.stream().flatMap(cause -> of(cause).stream()).toList();
    if (banners.size() < 2 || banners.stream().map(Banner::file).distinct().count() == 1) {
      return banners.stream()
          .findFirst()
          .map(banner ->
              overridable
                  ? banner
                  : new Banner(
                      banner.tone(), banner.title(), banner.text(), banner.file(), List.of()));
    }
    return Optional.of(
        new Banner(
            Tone.REFUSAL,
            messages.text("write.none.title"),
            banners.stream()
                .map(banner ->
                    messages.text(
                        "write.file-reason",
                        banner.file().map(WriteBanners::name).orElse(""),
                        banner.text()))
                .distinct()
                .collect(Collectors.joining("\n")),
            Optional.empty(),
            overridable ? List.of(anyway((Finished) causes.getFirst())) : List.of()));
  }

  private Banner.Action anyway(Finished refused) {
    return new Banner.Action(messages.text("write.anyway"), () -> overriding.accept(refused));
  }

  private Optional<Banner> finished(Finished finished) {
    Path file = finished.file();
    return switch (finished.result()) {
      case WriteResult.Written(_, _, List<WritePolicy.Reason> warnings) ->
          warnings.isEmpty()
              ? Optional.empty()
              : Optional.of(
                  new Banner(
                      Tone.WARNING,
                      messages.text("write.warning.title", name(file)),
                      warnings.stream()
                          .map(this::text)
                          .distinct()
                          .collect(Collectors.joining("\n")),
                      Optional.of(file),
                      List.of()));
      case WriteResult.NoChange _ -> Optional.empty();
      case WriteResult.Refused(List<Refusal> reasons) ->
          Optional.of(
              refusal(
                  file,
                  reasons.stream().map(this::text).distinct().collect(Collectors.joining("\n")),
                  finished.overriding().isEmpty() ? List.of() : List.of(anyway(finished))));
      case WriteResult.ChangedOnDisk(var snapshot) ->
          Optional.of(
              refusal(
                  file,
                  messages.text(
                      snapshot.isPresent() ? "write.changed-on-disk" : "write.gone-or-changing"),
                  List.of()));
      case WriteResult.ReplacedNotConfirmed open ->
          Optional.of(
              new Banner(
                  Tone.WARNING,
                  messages.text("write.unconfirmed.title", name(file)),
                  messages.text("write.unconfirmed.step." + kebab(open.step()), open.detail())
                      + " "
                      + messages.text("write.unconfirmed.holds." + kebab(open.holds())),
                  Optional.of(file),
                  List.of()));
      case WriteResult.RecoveryPending(String detail) ->
          Optional.of(refusal(file, messages.text("write.recovery-pending", detail), List.of()));
    };
  }

  private Banner refusal(Path file, String text, List<Banner.Action> actions) {
    return new Banner(
        Tone.REFUSAL,
        messages.text("write.refused.title", name(file)),
        text,
        Optional.of(file),
        actions);
  }

  /** A change that is possible is shown line by line elsewhere: see {@link #judgement}. */
  private Optional<Banner> rehearsed(Path file, Preview preview) {
    return switch (preview) {
      case Preview.Refused(List<Refusal> reasons) ->
          Optional.of(
              refusal(
                  file,
                  reasons.stream().map(this::text).distinct().collect(Collectors.joining("\n")),
                  List.of()));
      case Preview.NoChange _ ->
          Optional.of(
              new Banner(
                  Tone.INFORMATION,
                  messages.text("write.dry-run.title"),
                  messages.text("write.dry-run.same"),
                  Optional.of(file),
                  List.of()));
      case Preview.Change _ -> Optional.empty();
    };
  }

  /** Says how many lines a change that was only tried would add and remove. */
  public String lines(Path file, Preview.Change change) {
    DiffRows rows = DiffRows.of(change.diff());
    return messages.text(
        "write.dry-run.lines",
        file.getFileName().toString(),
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
      case Refusal.WriteFailed(_, String detail, Optional<Path> leftover) -> {
        List<String> texts = new ArrayList<>();
        texts.add(messages.text("write.reason.write-failed", detail));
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

  private static String name(Path file) {
    return file.getFileName().toString();
  }

  private static String kebab(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
