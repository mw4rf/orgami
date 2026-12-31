package orgami.app.shell;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.RowDrag;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalPage;
import orgami.app.journal.OpenLine;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.session.SessionState;
import orgami.app.views.WriterChanges;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DaySign;
import orgami.engine.preferences.DatePreferences.Shortcut;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.view.AgendaItem;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * What can be done with a line of the Journal in its place: the row of actions of the line that is
 * open, the buttons that move what is late to today and what is left in earlier notes to the note
 * of today, the drag onto a day of the week, and the link to the note of the day. All of it asks
 * what does the same elsewhere, and writes nothing itself. Used on the JavaFX Application Thread.
 */
final class JournalLines {
  /** What does the work. */
  record Actions(
      EntryActions entries,
      PageActions pages,
      NotebookActions notebook,
      ClockActions clocks,
      OverdueActions overdue,
      EarlierActions earlier,
      WriterChanges changes) {}

  /**
   * The window around the page.
   *
   * @param leave runs something once the text that is edited may be left
   * @param inSight whether the page is
   * @param ready whether the files are read
   * @param selected changes with the line that is selected
   */
  record Surroundings(
      Consumer<Runnable> leave,
      ObservableValue<Boolean> inSight,
      ObservableValue<Boolean> ready,
      ObservableValue<List<EntryInfo>> selected) {}

  private final JournalPage page;
  private final Messages messages;
  private final Commands commands;
  private final Actions actions;
  private final Supplier<SessionState> state;
  private final Surroundings around;
  private final OpenLine open;
  private final Map<Part, Function<EntryLine, List<OpenLine.Action>>> more = new HashMap<>();
  private final List<RowDrag> places = new ArrayList<>();

  /** Whether some line of the part Late can be moved to today. */
  private final BooleanProperty late = new SimpleBooleanProperty(this, "late");

  /** Whether some line of the part Earlier notes can be moved to the note of today. */
  private final BooleanProperty left = new SimpleBooleanProperty(this, "left");

  JournalLines(
      JournalPage page,
      Background background,
      Messages messages,
      Commands commands,
      Actions actions,
      Supplier<SessionState> state,
      Surroundings around) {
    this.page = page;
    this.messages = messages;
    this.commands = commands;
    this.actions = actions;
    this.state = state;
    this.around = around;
    this.open = new OpenLine(background, messages, new LineOwner());
    page.setUnderLine(line -> {
      open.show(line, state.get(), isWritable(line.entry()));
      return Optional.of(open);
    });
    actions.clocks().stateProperty().subscribe(_ -> open.showActions());
    addPlace(new DayDrops(page, actions.changes(), actions.entries(), messages));
    page.setPartAction(NamedPart.LATE, toToday());
    page.dayProperty().subscribe(_ -> late.set(canMoveLate()));
    page.setPartAction(NamedPart.EARLIER_NOTES, carryOver());
    addActions(NamedPart.EARLIER_NOTES, this::toNoteOfToday);
    page.dayProperty().subscribe(_ -> left.set(canCarryOver()));
    actions
        .earlier()
        .obstacleProperty()
        .subscribe(_ -> {
          left.set(canCarryOver());
          open.showActions();
        });

    commands.presentWhile(CommandId.LINK_TO_DAY_NOTE, actions.notebook().dailyProperty());
    BooleanBinding onLine =
        Bindings.createBooleanBinding(
            () -> around.inSight().getValue() && around.ready().getValue() && canLink(),
            around.inSight(),
            around.ready(),
            around.selected(),
            page.dayProperty());
    commands.on(
        CommandId.LINK_TO_DAY_NOTE,
        () -> page.entry().ifPresent(this::link),
        actions.entries().available().and(onLine),
        messages.text("palette.reason.no-entry"));
    commands.refuseWhile(
        CommandId.LINK_TO_DAY_NOTE,
        Bindings.createBooleanBinding(() -> !around.inSight().getValue(), around.inSight()),
        messages.text("palette.reason.no-journal"));
  }

  // --- For other parts of the journal ----------------------------------------

  /**
   * Adds actions to the open lines of a part, before the menu that is the last one. They are asked
   * for each time that the line is shown.
   */
  void addActions(Part part, Function<EntryLine, List<OpenLine.Action>> some) {
    more.merge(
        part,
        some,
        (before, after) ->
            line -> {
              List<OpenLine.Action> all = new ArrayList<>(before.apply(line));
              all.addAll(after.apply(line));
              return all;
            });
    open.showActions();
  }

  /** Adds a place where every line can be dragged; none is where another one is. */
  void addPlace(RowDrag place) {
    places.add(place);
    page.setRowDrag(new RowDrags(places), this::staysBecause);
  }

  /** The date of such a line is not one that a plan could take the place of. */
  private Optional<String> staysBecause(EntryLine line) {
    return line.line()
        .item()
        .filter(item -> item.kind() == AgendaItem.Kind.INACTIVE)
        .map(_ -> messages.text("row.not-dragged", messages.text("calendar.move.inactive")));
  }

  // --- The open line ---------------------------------------------------------

  /** A dry run would show each change in a sheet: here it offers none. */
  private boolean isWritable(EntryInfo entry) {
    return !isDryRun() && actions.changes().obstacle(entry.file().path()).isEmpty();
  }

  private boolean isDryRun() {
    return state.get().preferences().safety().dryRun();
  }

  private EntryInfo now(EntryInfo entry) {
    return SelectedEntry.now(entry, state.get().content());
  }

  private final class LineOwner implements OpenLine.Owner {
    @Override
    public void check(EntryLine line, BoxPlace box) {
      around.leave().accept(() -> actions.pages().toggle(line.entry().file().path(), box));
    }

    @Override
    public void toggle(EntryInfo task) {
      around
          .leave()
          .accept(() -> {
            EntryInfo now = now(task);
            // One that has changed its state meanwhile is not changed back.
            if (now.keyword().equals(task.keyword())) {
              actions.entries().toggle(List.of(now));
            }
          });
    }

    @Override
    public List<OpenLine.Action> actions(EntryLine line) {
      return JournalLines.this.actionsOf(line);
    }

    @Override
    public void focusLines() {
      page.returnToLine();
    }

    @Override
    public boolean goOn() {
      return page.goToNextLine();
    }

    @Override
    public void close() {
      page.closeLine();
    }

    @Override
    public void reveal(Node node) {
      page.reveal(node);
    }
  }

  private List<OpenLine.Action> actionsOf(EntryLine line) {
    EntryInfo entry = line.entry();
    boolean writable = isWritable(entry);
    boolean runs = actions.clocks().isRunning(entry);
    Command clock = commands.get(runs ? CommandId.CLOCK_OUT : CommandId.CLOCK_IN);
    List<OpenLine.Action> all = new ArrayList<>();
    all.add(
        action(
            "state",
            messages.text("inspector.state"),
            messages.text("journal.line.state"),
            writable,
            (shown, place) -> actions.entries().showStates(now(shown.entry()), place)));
    all.add(
        action(
            "schedule",
            messages.text("journal.line.schedule"),
            messages.text("journal.line.schedule.spoken"),
            writable,
            (shown, place) -> showSchedule(shown.entry(), place)));
    all.add(
        action(
            "clock",
            clock.title(),
            clock.title(),
            writable && (runs || actions.clocks().canStart(entry)),
            // It is for the line that is selected, which this one is.
            (_, _) -> clock.run()));
    all.add(
        new OpenLine.Action(
            "open",
            messages.text("journal.line.open"),
            messages.text("journal.line.open.spoken"),
            true,
            (shown, _) -> page.openEntry(shown.entry())));
    if (actions.notebook().dailyProperty().get()) {
      all.add(
          action(
              "link",
              messages.text("journal.line.link"),
              messages.text("journal.line.link"),
              canLink(),
              (shown, _) -> link(shown.entry())));
    }
    all.addAll(more.getOrDefault(line.part(), _ -> List.of()).apply(line));
    all.add(
        action(
            "menu",
            "…",
            messages.text("journal.line.more"),
            true,
            (shown, place) -> actions.entries().showMenu(shown.entry(), place)));
    return all;
  }

  /** An action that is done once the text that is edited may be left. */
  private OpenLine.Action action(
      String key, String text, String name, boolean enabled, BiConsumer<EntryLine, Node> run) {
    return new OpenLine.Action(
        key,
        text,
        name,
        enabled,
        (line, place) -> around.leave().accept(() -> run.accept(line, place)));
  }

  /** The days that the popover of a date has buttons for too, the popover, and no date. */
  private void showSchedule(EntryInfo shown, Node place) {
    if (!actions.entries().available().get()) {
      return;
    }
    SessionState now = state.get();
    ContextMenu menu = new ContextMenu();
    for (Shortcut one : List.of(Shortcut.TODAY, Shortcut.TOMORROW, Shortcut.NEXT_WEEK)) {
      one.day(
              now.today(),
              now.preferences().agenda().weekStart(),
              now.preferences().calendar().weekendDays())
          .ifPresent(day ->
              menu.getItems()
                  .add(
                      item(
                          messages.text("popover.date.shortcut." + one.word()),
                          () -> schedule(shown, day))));
    }
    MenuItem none =
        item(
            messages.text("journal.line.no-date"),
            () -> actions.entries().removeDate(List.of(now(shown)), PlanningKeyword.SCHEDULED));
    none.setDisable(!EntryDates.hasDate(new SelectedEntry(now(shown)), PlanningKeyword.SCHEDULED));
    menu.getItems()
        .addAll(
            new SeparatorMenuItem(),
            item(
                messages.text("journal.line.a-date"),
                () ->
                    actions
                        .entries()
                        .editDate(List.of(now(shown)), PlanningKeyword.SCHEDULED, place)),
            none);
    menu.show(place, Side.BOTTOM, 0, 0);
  }

  private static MenuItem item(String name, Runnable action) {
    MenuItem item = new MenuItem(name);
    item.setMnemonicParsing(false);
    item.setOnAction(_ -> action.run());
    return item;
  }

  /** The times of the entry, its repetition and its warning stay, as with a drop. */
  private void schedule(EntryInfo shown, LocalDate day) {
    actions.entries().drop(List.of(now(shown)), new TimeBlock(day, Optional.empty()));
  }

  // --- The link in the note --------------------------------------------------

  /** Whether the note of the day that is shown can have a link to the selected line. */
  private boolean canLink() {
    Optional<LocalDate> day = page.day().map(JournalDay::day);
    if (page.entry().isEmpty() || day.isEmpty() || isDryRun()) {
      return false;
    }
    return actions
        .notebook()
        .ofDay(day.get(), state.get())
        .filter(note ->
            switch (note) {
              case NotebookActions.OfDay.There there ->
                  actions.changes().obstacle(there.passage().path()).isEmpty();
              case NotebookActions.OfDay.Missing _ -> true;
              case NotebookActions.OfDay.Refused _ -> false;
            })
        .isPresent();
  }

  private void link(EntryInfo entry) {
    page.day()
        .map(JournalDay::day)
        .ifPresent(
            day -> around.leave().accept(() -> actions.notebook().linkInDay(now(entry), day)));
  }

  // --- What is late ----------------------------------------------------------

  private Button toToday() {
    Button button = new Button(messages.text("journal.late.to-today"));
    button.setAccessibleText(messages.text("journal.late.to-today.spoken"));
    button.getStyleClass().add("line-action");
    button.setMinWidth(Button.USE_PREF_SIZE);
    button.disableProperty().bind(late.not());
    button.setOnAction(_ -> around.leave().accept(() -> actions.overdue().ask(lateEntries())));
    return button;
  }

  /** The entries that are late by their scheduled date, and not by a deadline. */
  private List<EntryInfo> lateEntries() {
    return page.day().flatMap(day -> day.part(NamedPart.LATE)).stream()
        .flatMap(part -> part.entries().stream())
        .filter(line -> line.line().sign() instanceof DaySign.DaysLate)
        .map(EntryLine::entry)
        .distinct()
        .toList();
  }

  private boolean canMoveLate() {
    return !isDryRun() && OverdueActions.isAny(lateEntries(), state.get());
  }

  // --- What is left in earlier notes -----------------------------------------

  private Button carryOver() {
    Button button = new Button(messages.text("journal.earlier.carry-over"));
    button.setAccessibleText(messages.text("journal.earlier.carry-over.spoken"));
    button.getStyleClass().add("line-action");
    button.setMinWidth(Button.USE_PREF_SIZE);
    button.disableProperty().bind(left.not());
    button.setOnAction(_ -> around.leave().accept(() -> actions.earlier().ask(earlierEntries())));
    return button;
  }

  private List<OpenLine.Action> toNoteOfToday(EntryLine line) {
    return List.of(
        action(
            "to-note",
            messages.text("journal.earlier.to-note"),
            messages.text("journal.earlier.to-note.spoken"),
            canCarryOver(line.entry()),
            (shown, _) -> actions.earlier().move(now(shown.entry()))));
  }

  private List<EntryInfo> earlierEntries() {
    return page.day().flatMap(day -> day.part(NamedPart.EARLIER_NOTES)).stream()
        .flatMap(part -> part.entries().stream())
        .map(EntryLine::entry)
        .toList();
  }

  private boolean canCarryOver() {
    return earlierEntries().stream().anyMatch(this::canCarryOver);
  }

  private boolean canCarryOver(EntryInfo entry) {
    return isWritable(entry) && actions.earlier().obstacleProperty().get().isEmpty();
  }
}
