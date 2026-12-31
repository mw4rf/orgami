package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.Node;
import orgami.app.controls.DateTimePopover;
import orgami.app.controls.DateTimePopover.Advice;
import orgami.app.controls.DateTimePopover.Answer;
import orgami.app.controls.DateTimePopover.Chosen;
import orgami.app.controls.DateTimePopover.Kind;
import orgami.app.controls.DateTimePopover.Removed;
import orgami.app.controls.DateTimePopover.Request;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.views.ReadOnlyTexts;
import orgami.app.write.Change;
import orgami.app.write.DateChanges;
import orgami.app.write.DateChanges.Plan;
import orgami.app.write.DateDraft;
import orgami.app.write.DateDraft.Wanted;
import orgami.app.write.DateEditor;
import orgami.app.write.DatePicker;
import orgami.app.write.EachEntry;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Opens the {@link DateTimePopover} on the dates of entries, and submits what the user decides. For
 * entries that cannot be written it says why, and opens nothing.
 */
final class EntryDates implements DateEditor, DatePicker {
  private static final String SET_DATE = "set-planning-date";

  private final MainWindow window;
  private final Messages messages;
  private final Supplier<SessionState> state;
  private final Consumer<Change> submitter;
  private final BiConsumer<SelectedEntry, String> refuser;
  private final Several several;
  private final ReadOnlyBooleanWrapper open = new ReadOnlyBooleanWrapper(this, "open");

  /** Changes several entries, each as it is by then. */
  @FunctionalInterface
  interface Several {
    void change(List<SelectedEntry> entries, EachEntry.Command command);
  }

  /**
   * @param refuser says why an entry cannot be changed
   */
  EntryDates(
      MainWindow window,
      Messages messages,
      Supplier<SessionState> state,
      Consumer<Change> submitter,
      BiConsumer<SelectedEntry, String> refuser,
      Several several) {
    this.window = window;
    this.messages = messages;
    this.state = state;
    this.submitter = submitter;
    this.refuser = refuser;
    this.several = several;
  }

  /** Whether the user is changing a date. */
  ReadOnlyBooleanProperty openProperty() {
    return open.getReadOnlyProperty();
  }

  @Override
  public void edit(List<SelectedEntry> entries, Target target, Node place) {
    if (open.get() || window.sheets().openProperty().get() || isObstructed(entries)) {
      return;
    }
    switch (target) {
      case Planned(PlanningKeyword which) -> editPlanned(entries, which, place);
      case Timestamp timestamp -> editTimestamp(entries.getFirst(), timestamp, place);
    }
  }

  /** Opens over the sheet that asks. */
  @Override
  public void pick(
      PlanningKeyword which,
      Optional<PlannedDate> now,
      Node place,
      Consumer<Optional<PlannedDate>> picked) {
    if (open.get()) {
      return;
    }
    open(
        Request.forNewEntry(kind(which), messages.text("capture.title"), now, proposed()),
        place,
        answer ->
            picked.accept(
                switch (answer) {
                  case Chosen(DateDraft wish) -> Optional.of(wish.planned());
                  case Removed _ -> Optional.empty();
                }));
  }

  /**
   * Lets the user choose the date of a timestamp in a text that is edited.
   *
   * @param old the one that is there, if there is one
   */
  void pickTimestamp(String about, Optional<DateDraft> old, Node place, Consumer<When> picked) {
    if (open.get() || window.sheets().openProperty().get()) {
      return;
    }
    DateDraft draft = old.orElseGet(() -> DateDraft.on(proposed()));
    open(
        new Request(
            Kind.TIMESTAMP, about, draft, false, false, false, true, "", _ -> Optional.empty()),
        place,
        answer -> {
          if (answer instanceof Chosen(DateDraft wish)) {
            picked.accept(wish.when(Optional.empty()));
          }
        });
  }

  /** The day that the popover opens on where there is no date yet. */
  private LocalDate proposed() {
    SessionState now = state.get();
    return switch (now.preferences().dates().startOn()) {
      case TODAY -> now.today();
      case TOMORROW -> now.today().plusDays(1);
    };
  }

  private static Kind kind(PlanningKeyword which) {
    return which == PlanningKeyword.DEADLINE ? Kind.DEADLINE : Kind.SCHEDULED;
  }

  /**
   * Schedules entries at the place of a calendar where they were dropped, as the command does with
   * the same date. What the popover would warn of is refused here: nobody was asked.
   */
  void drop(List<SelectedEntry> entries, TimeBlock block) {
    if (isObstructed(entries)) {
      return;
    }
    int length = TimeBlock.addedMinutes(state.get().preferences());
    if (entries.size() > 1) {
      several.change(
          entries,
          new EachEntry.Command(
              SET_DATE,
              entry -> {
                Plan plan = block.schedule(entry, length);
                return plan instanceof DateChanges.Do(_, Optional<DateChanges.Remark> loss)
                        && loss.isPresent()
                    ? new EachEntry.Impossible(loss.get().key())
                    : EachEntry.wish(plan);
              }));
      return;
    }
    for (SelectedEntry entry : entries) {
      switch (block.schedule(entry, length)) {
        case DateChanges.Same _ -> {}
        case DateChanges.Impossible(var reason) ->
            refuser.accept(entry, messages.text(reason.key()));
        case DateChanges.Do(Change change, var loss) ->
            loss.ifPresentOrElse(
                reason -> refuser.accept(entry, messages.text(reason.key())),
                () -> submitter.accept(change));
      }
    }
  }

  /** Removes the date of the entries that have it. */
  void remove(List<SelectedEntry> entries, PlanningKeyword which) {
    List<SelectedEntry> dated = entries.stream().filter(entry -> hasDate(entry, which)).toList();
    if (isObstructed(dated)) {
      return;
    }
    if (dated.size() > 1) {
      several.change(
          dated,
          new EachEntry.Command(
              "remove-planning-date",
              entry ->
                  hasDate(entry, which)
                      ? new EachEntry.Do(DateChanges.remove(entry, which))
                      : new EachEntry.Same()));
    } else {
      dated.forEach(entry -> submitter.accept(DateChanges.remove(entry, which)));
    }
  }

  static boolean hasDate(SelectedEntry entry, PlanningKeyword which) {
    return DateChanges.planned(entry, which).isPresent();
  }

  /**
   * Says why none of the entries can be written, in the words of the inspector. If only some
   * cannot, the others can still be changed.
   */
  private boolean isObstructed(List<SelectedEntry> entries) {
    if (entries.isEmpty() || entries.stream().anyMatch(entry -> obstacle(entry).isEmpty())) {
      return false;
    }
    refuser.accept(entries.getFirst(), obstacle(entries.getFirst()).orElseThrow());
    return true;
  }

  private Optional<String> obstacle(SelectedEntry entry) {
    SessionState now = state.get();
    return now.hasInvalidPreferences()
        ? Optional.of(messages.text("write.blocked.invalid-preferences"))
        : Optional.ofNullable(now.content().files().get(entry.path())).stream()
            .flatMap(file -> file.readOnlyReasons().stream())
            .map(one ->
                messages.text("write.reason.read-only") + " " + ReadOnlyTexts.text(one, messages))
            .findFirst();
  }

  private void editPlanned(List<SelectedEntry> entries, PlanningKeyword which, Node place) {
    boolean several = entries.size() > 1;
    List<Optional<DateStamp>> stamps =
        entries.stream()
            .map(entry -> DateChanges.planned(entry, which).flatMap(DateChanges::stamp))
            .toList();
    Optional<DateStamp> common =
        stamps.stream().distinct().count() == 1 ? stamps.getFirst() : Optional.empty();
    DateDraft draft =
        common
            .map(stamp -> DateDraft.of(stamp, state.get().today()))
            .orElseGet(() -> DateDraft.on(proposed()));
    if (several) {
      draft =
          new DateDraft(draft.day(), new Wanted.Own<>(), new Wanted.Own<>(), new Wanted.Own<>());
    }
    open(
        new Request(
            kind(which),
            several ? messages.count("inspector.several", entries.size()) : title(entries),
            draft,
            entries.stream().anyMatch(entry -> hasDate(entry, which)),
            several,
            !several && common.filter(DateChanges::hasCookie).isPresent(),
            true,
            "",
            wish -> advice(entries, entry -> DateChanges.set(entry, which, wish))),
        place,
        answer -> {
          switch (answer) {
            case Chosen(DateDraft wish) ->
                submit(entries, entry -> DateChanges.set(entry, which, wish));
            case Removed _ -> remove(entries, which);
          }
        });
  }

  private void editTimestamp(SelectedEntry entry, Timestamp target, Node place) {
    Optional<OrgTimestamp> old = OrgTimestamp.parse(target.written());
    Optional<DateStamp> stamp = old.flatMap(DateChanges::stamp);
    if (stamp.isEmpty()) {
      refuser.accept(entry, messages.text("operation.unusual-timestamp"));
      return;
    }
    String remark =
        old.get() instanceof DateRange range
            ? range
                .end()
                .date()
                .toLocalDate()
                .map(day ->
                    messages.text(
                        "popover.date.range",
                        new DateWords(messages, state.get().today()).full(day)))
                .orElse("")
            : DateChanges.hasCookie(stamp.get()) ? messages.text("popover.date.cookies-stay") : "";
    open(
        new Request(
            Kind.TIMESTAMP,
            title(List.of(entry)),
            DateDraft.of(stamp.get(), state.get().today()),
            false,
            false,
            false,
            old.get() instanceof DateStamp,
            remark,
            wish -> advice(List.of(entry), one -> DateChanges.move(one, target, wish))),
        place,
        answer -> {
          if (answer instanceof Chosen(DateDraft wish)) {
            submit(List.of(entry), one -> DateChanges.move(one, target, wish));
          }
        });
  }

  private static String title(List<SelectedEntry> entries) {
    return entries.getFirst().info().title();
  }

  private void open(Request request, Node place, Consumer<Answer> answer) {
    SessionState now = state.get();
    DateTimePopover popover =
        new DateTimePopover(
            messages,
            window.overlay(),
            now.today(),
            now.preferences().agenda().weekStart(),
            now.preferences().calendar().weekendDays(),
            request,
            answer);
    popover.setOnClosed(() -> open.set(false));
    open.set(true);
    popover.open(place);
  }

  /**
   * What is told of a wish: the first thing that forbids it, else the first that it costs. What
   * only some of the entries cannot have does not keep the others from it.
   */
  private Optional<Advice> advice(
      List<SelectedEntry> entries, Function<SelectedEntry, Plan> planner) {
    Optional<Advice> loss = Optional.empty();
    Optional<String> impossible = Optional.empty();
    int refused = 0;
    boolean possible = false;
    for (SelectedEntry entry : entries) {
      switch (planner.apply(entry)) {
        case DateChanges.Impossible(var reason) -> {
          impossible = impossible.or(() -> Optional.of(messages.text(reason.key())));
          refused++;
        }
        case DateChanges.Do(_, var lost) -> {
          loss = loss.or(() -> lost.map(one -> new Advice(false, messages.text(one.key()))));
          possible = true;
        }
        case DateChanges.Same _ -> {}
      }
    }
    if (impossible.isEmpty()) {
      return loss;
    }
    return Optional.of(
        possible
            ? new Advice(
                false,
                messages.text(
                    "several.date.not-all",
                    messages.whole(refused),
                    messages.whole(entries.size()),
                    impossible.get()))
            : new Advice(true, impossible.get()));
  }

  private void submit(List<SelectedEntry> entries, Function<SelectedEntry, Plan> planner) {
    if (entries.size() > 1) {
      several.change(
          entries, new EachEntry.Command(SET_DATE, entry -> EachEntry.wish(planner.apply(entry))));
      return;
    }
    for (SelectedEntry entry : entries) {
      if (planner.apply(entry) instanceof DateChanges.Do(Change change, _)) {
        submitter.accept(change);
      }
    }
  }
}
