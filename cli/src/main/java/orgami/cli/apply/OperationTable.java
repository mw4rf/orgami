package orgami.cli.apply;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import orgami.engine.operations.AddNote;
import orgami.engine.operations.ArchiveInFile;
import orgami.engine.operations.ArchiveToSibling;
import orgami.engine.operations.Archiving;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CaptureTemplates;
import orgami.engine.operations.CaptureTemplates.Asked;
import orgami.engine.operations.ClockCancel;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreateDayWithProperty;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.operations.DateMove;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.DeleteSubtree;
import orgami.engine.operations.Demote;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.EnsureIds;
import orgami.engine.operations.InsertHeading;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.MovedSubtree;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Promote;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refile;
import orgami.engine.operations.RefileAdd;
import orgami.engine.operations.RefilePlace;
import orgami.engine.operations.RefileRemove;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.RemoveDate;
import orgami.engine.operations.RemoveTag;
import orgami.engine.operations.RenameKeyword;
import orgami.engine.operations.RenameTag;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.ReplaceBody;
import orgami.engine.operations.RestoreEntry;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.SetTitle;
import orgami.engine.operations.SetWarning;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.operations.ToggleOrdered;
import orgami.engine.operations.UpdateCookies;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.IdPreferences.LetterCase;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.PriorityRange;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.store.EntryRef;

/**
 * Every operation by its name, {@link Operation#name}, with the reader of its arguments. An
 * operation that is not here cannot be applied from the command line, and a test fails.
 *
 * <p>What the user calls one change may be several operations: which one, or which two, depends on
 * where things are. Their names then lead to the same reader, and the change is always made whole:
 * there is no way to ask for one half of a move to another file.
 */
final class OperationTable {
  /**
   * What an operation is read with.
   *
   * @param preferences those that the files are read with
   * @param now the time that is recorded
   * @param home what {@code ~} stands for
   */
  record Context(OrgDirectory files, Preferences preferences, LocalDateTime now, Path home) {}

  /** Makes the changes: one, or the one that adds a text and the one that removes it. */
  interface Reader {
    List<Change> read(Arguments arguments, Context context);
  }

  /**
   * @param names of the operations that it may make
   * @param usage its arguments, for the user
   */
  record Command(List<String> names, String usage, Reader reader) {}

  private static final String NOTE = "[--note TEXT | --note-file FILE | --no-note]";
  private static final String ID = "ID";

  /** What answers the question about a clock that runs already. */
  static final String RUNNING_CLOCK = "--close-running or --cancel-running";

  static final List<Command> COMMANDS =
      List.of(
          one(
              "set-state",
              "ENTRY (--state KEYWORD | --no-state) "
                  + NOTE
                  + " [--continue-far | --end-repetition]",
              OperationTable::setState),
          one(
              "set-state-with-properties",
              "ENTRY (--state KEYWORD | --no-state) --property KEY=TEXT [--property KEY=TEXT]... "
                  + NOTE
                  + " [--continue-far | --end-repetition]; the properties are written first",
              OperationTable::setStateWithProperties),
          one(
              "set-priority",
              "ENTRY (--priority X | --none | --up [--again] | --down [--again])",
              OperationTable::setPriority),
          one(
              "set-tags",
              "ENTRY --tags A:B:C; all the tags, '' for none",
              (a, c) -> onEntry(a, c, new SetTags(a.required("--tags", Values::tags)))),
          one(
              "rename-tag",
              "FILE --tag TAG --to TAG; on its headlines and in its FILETAGS and TAGS lines",
              (a, c) -> onFile(a, c, new RenameTag(a.required("--tag"), a.required("--to")))),
          one(
              "rename-keyword",
              "FILE --keyword WORD --to WORD [--in-preferences]; without it, only a file that"
                  + " declares its keywords changes",
              (a, c) ->
                  onFile(
                      a,
                      c,
                      new RenameKeyword(
                          a.required("--keyword"),
                          a.required("--to"),
                          a.flag("--in-preferences")))),
          one(
              "remove-tag",
              "FILE --tag TAG; from its headlines and from its FILETAGS and TAGS lines",
              (a, c) -> onFile(a, c, new RemoveTag(a.required("--tag")))),
          one(
              "set-planning-date",
              "ENTRY --kind scheduled|deadline"
                  + " --date 'YYYY-MM-DD [HH:MM[-HH:MM]] [REPEATER] [WARNING]' "
                  + NOTE,
              OperationTable::setDate),
          one(
              "remove-planning-date",
              "ENTRY --kind scheduled|deadline " + NOTE,
              (a, c) ->
                  onEntry(a, c, new RemoveDate(a.required("--kind", Values::kind), a.note()))),
          one(
              "set-warning",
              "ENTRY --kind scheduled|deadline --days N",
              (a, c) ->
                  onEntry(
                      a,
                      c,
                      new SetWarning(
                          a.required("--kind", Values::kind),
                          a.required("--days", Integer::valueOf)))),
          one(
              "move-timestamp",
              "ENTRY --at LINE[:COLUMN [--range]]"
                  + " (--days N | --minutes N | --until HH:MM | --to 'YYYY-MM-DD [HH:MM[-HH:MM]]')",
              OperationTable::moveTimestamp),
          one(
              "set-title",
              "ENTRY --title TEXT",
              (a, c) -> onEntry(a, c, new SetTitle(a.required("--title")))),
          one("set-property", "(ENTRY | FILE) --key KEY --value TEXT", OperationTable::setProperty),
          one("delete-property", "(ENTRY | FILE) --key KEY", OperationTable::deleteProperty),
          one(
              "ensure-id",
              "(ENTRY | FILE) [--id IDENTIFIER]; a new one without it",
              OperationTable::ensureId),
          one("ensure-ids", "FILE", OperationTable::ensureIds),
          one(
              "insert-heading",
              "(ENTRY (--after | --after-parent | --above | --below LINE)"
                  + " [--child] [--task] | FILE) --title TEXT",
              OperationTable::insertHeading),
          one(
              "capture-entry",
              "(ENTRY | FILE [--create] [--date-tree YYYY-MM-DD]"
                  + " [--under TITLE]...) --title TEXT [--position first|last|by-date-desc]"
                  + " [--keyword KEYWORD] [--priority X] [--tags A:B] [--scheduled DATE]"
                  + " [--deadline DATE] [--property KEY=TEXT]... [--body TEXT | --body-file FILE];"
                  + " or [ENTRY | FILE ...] --template KEY --title TEXT and what the template asks for",
              OperationTable::capture),
          one(
              "move-subtree",
              "ENTRY --siblings N; upwards if negative",
              (a, c) -> onEntry(a, c, new MoveSubtree(a.required("--siblings", Integer::valueOf)))),
          new Command(
              List.of("refile-entry", "refile-add", "refile-remove"),
              "ENTRY --to (ENTRY | FILE [--create]) [--first | --last] [--log none|time|note] "
                  + NOTE,
              OperationTable::refile),
          one(
              "promote-entry",
              "ENTRY [--alone]; without the entries it contains",
              (a, c) -> onEntry(a, c, new Promote(!a.flag("--alone")))),
          one(
              "demote-entry",
              "ENTRY [--alone]",
              (a, c) -> onEntry(a, c, new Demote(!a.flag("--alone")))),
          new Command(
              List.of("archive-add", "archive-remove", "archive-in-file"),
              "ENTRY; to the location that Org reads in the entry, the file or the preferences",
              OperationTable::archive),
          one("archive-to-sibling", "ENTRY", (a, c) -> onEntry(a, c, new ArchiveToSibling())),
          one("toggle-archive-tag", "ENTRY", (a, c) -> onEntry(a, c, new ToggleArchiveTag())),
          one("toggle-ordered", "ENTRY", (a, c) -> onEntry(a, c, new ToggleOrdered())),
          one("add-note", "ENTRY " + NOTE, (a, c) -> onEntry(a, c, new AddNote(a.note()))),
          one(
              "clock-in",
              "ENTRY [--close-running [--end YYYY-MM-DDTHH:MM] "
                  + NOTE
                  + " | --cancel-running]; for the clock that runs, in whatever file",
              OperationTable::clockIn),
          one(
              "clock-out",
              "ENTRY [--end YYYY-MM-DDTHH:MM] " + NOTE,
              (a, c) -> onEntry(a, c, clockOut(a))),
          one("clock-cancel", "ENTRY", (a, c) -> onEntry(a, c, new ClockCancel())),
          one(
              "update-cookies",
              "(ENTRY | FILE)",
              (a, c) -> {
                Place place = c.files().place(reference(a));
                return List.of(Change.of(place, new UpdateCookies(!place.isEntry())));
              }),
          one(
              "toggle-checkbox",
              "(ENTRY | FILE) --item LINE" + " [--change toggle|presence|partial] [--every-level]",
              OperationTable::toggleCheckbox),
          one(
              "edit-body",
              "(ENTRY [--subtree] | FILE) (--body TEXT | --body-file FILE)",
              OperationTable::editBody),
          one(
              "delete-subtree",
              "ENTRY [--count N]",
              (a, c) ->
                  onEntry(a, c, new DeleteSubtree(a.option("--count", Values::count).orElse(1)))),
          one(
              "restore-entry",
              "FILE --version-file FILE --entry LINE; the entry whose headline is this line of the"
                  + " version, with those it contains, takes the place of the one of FILE",
              OperationTable::restoreEntry),
          one("create-file", "FILE (--body TEXT | --body-file FILE)", OperationTable::createFile),
          one(
              "create-day",
              "FILE [--create] --date YYYY-MM-DD; its heading in the date tree of the file",
              OperationTable::createDay),
          one(
              "create-day-with-property",
              "FILE [--create] --date YYYY-MM-DD --key KEY --value TEXT; its heading in the date"
                  + " tree of the file, with a property",
              OperationTable::createDayWithProperty),
          one(
              "create-period",
              "FILE [--create] --period (weekly | monthly | yearly) --date YYYY-MM-DD; the heading"
                  + " of this week, month or year in the date tree of the file",
              OperationTable::createPeriod));

  /** The same by the name of each operation. */
  static final Map<String, Command> BY_NAME = byName();

  private OperationTable() {}

  private static Command one(String name, String usage, Reader reader) {
    return new Command(List.of(name), usage, reader);
  }

  private static Map<String, Command> byName() {
    Map<String, Command> all = new LinkedHashMap<>();
    for (Command command : COMMANDS) {
      for (String name : command.names()) {
        if (all.put(name, command) != null) {
          throw new IllegalStateException("twice in the table: " + name);
        }
      }
    }
    return Map.copyOf(all);
  }

  private static String reference(Arguments arguments) {
    return arguments.word("FILE:LINE, id:IDENTIFIER or FILE");
  }

  private static List<Change> onEntry(Arguments arguments, Context context, Operation operation) {
    return List.of(Change.of(context.files().entry(reference(arguments)), operation));
  }

  private static List<Change> onFile(Arguments arguments, Context context, Operation operation) {
    return List.of(Change.of(context.files().file(reference(arguments)), operation));
  }

  private static List<Change> setState(Arguments a, Context c) {
    return onEntry(a, c, newState(a));
  }

  private static List<Change> setStateWithProperties(Arguments a, Context c) {
    Place place = c.files().entry(reference(a));
    List<SetProperty> properties =
        properties(a).stream()
            .map(one -> new SetProperty(PropertyHolder.ENTRY, one.key(), one.value()))
            .toList();
    if (properties.isEmpty()) {
      throw Stopped.wrong("--property is expected");
    }
    List<SetProperty> identifiers =
        properties.stream().filter(one -> one.key().equalsIgnoreCase(ID)).toList();
    identifiers.forEach(one -> c.files().requireUnused(one.value().strip(), Optional.of(place)));
    return List.of(
        new Change(
            place, new SetStateWithProperties(properties, newState(a)), !identifiers.isEmpty()));
  }

  private static SetState newState(Arguments a) {
    Optional<String> state = a.option("--state");
    if (a.flag("--no-state") == state.isPresent()) {
      throw Stopped.wrong("either --state or --no-state is expected");
    }
    Repetition repetition =
        switch (a.oneOf("--continue-far", "--end-repetition").orElse("")) {
          case "--continue-far" -> Repetition.CONTINUE_FAR;
          case "--end-repetition" -> Repetition.END;
          default -> Repetition.CONTINUE;
        };
    return new SetState(state, a.note(), repetition);
  }

  private static List<Change> setPriority(Arguments a, Context c) {
    Optional<Integer> value = a.option("--priority", OperationTable::priority);
    Optional<String> other = a.oneOf("--none", "--up", "--down");
    if (value.isPresent() == other.isPresent()) {
      throw Stopped.wrong("one of --priority, --none, --up and --down is expected");
    }
    SetPriority.Choice choice =
        switch (other.orElse("")) {
          case "--none" -> new SetPriority.Choice.None();
          case "--up" -> new SetPriority.Choice.Step(true, a.flag("--again"));
          case "--down" -> new SetPriority.Choice.Step(false, a.flag("--again"));
          default -> new SetPriority.Choice.Value(value.orElseThrow());
        };
    return onEntry(a, c, new SetPriority(choice));
  }

  private static int priority(String text) {
    if (!text.matches("[A-Z]|[0-9]{1,2}")) {
      throw new IllegalArgumentException("not a priority");
    }
    return PriorityRange.read(text);
  }

  private static List<Change> setDate(Arguments a, Context c) {
    NewEntry.PlannedDate date = a.required("--date", Values::date);
    return onEntry(
        a,
        c,
        new SetDate(
            a.required("--kind", Values::kind),
            date.when(),
            date.repeater(),
            date.delay(),
            a.note()));
  }

  private static List<Change> moveTimestamp(Arguments a, Context c) {
    List<DateMove> moves = new ArrayList<>();
    a.option("--days", Integer::valueOf).map(DateMove.ByDays::new).ifPresent(moves::add);
    a.option("--minutes", Integer::valueOf).map(DateMove.ByMinutes::new).ifPresent(moves::add);
    a.option("--until", Values::clockTime).map(DateMove.Until::new).ifPresent(moves::add);
    a.option("--to", Values::when).map(DateMove.To::new).ifPresent(moves::add);
    if (moves.size() != 1) {
      throw Stopped.wrong("one of --days, --minutes, --until and --to is expected");
    }
    Place place = c.files().entry(reference(a));
    return List.of(
        Change.of(
            place,
            new EntryText(place).move(a.required("--at"), a.flag("--range"), moves.getFirst())));
  }

  private static PropertyHolder holder(Place place) {
    return place.isEntry() ? PropertyHolder.ENTRY : PropertyHolder.FILE;
  }

  private static List<Change> setProperty(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    String key = a.required("--key");
    String value = a.required("--value");
    boolean identifier = key.equalsIgnoreCase(ID);
    if (identifier) {
      c.files().requireUnused(value.strip(), Optional.of(place));
    }
    return List.of(new Change(place, new SetProperty(holder(place), key, value), identifier));
  }

  private static List<Change> deleteProperty(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    String key = a.required("--key");
    return List.of(
        new Change(place, new DeleteProperty(holder(place), key), key.equalsIgnoreCase(ID)));
  }

  private static List<Change> ensureId(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    Optional<String> id = a.option("--id");
    id.ifPresent(given -> c.files().requireUnused(given, Optional.of(place)));
    return List.of(
        new Change(place, new EnsureId(holder(place), id.orElseGet(() -> newIdentifier(c))), true));
  }

  private static List<Change> ensureIds(Arguments a, Context c) {
    Place place = c.files().file(reference(a));
    List<String> ids = new ArrayList<>();
    for (int i = EnsureIds.missing(place.existing()); i > 0; i--) {
      ids.add(newIdentifier(c));
    }
    return List.of(Change.of(place, new EnsureIds(ids)));
  }

  private static String newIdentifier(Context c) {
    return newIdentifier(c.preferences());
  }

  static String newIdentifier(Preferences preferences) {
    String id = UUID.randomUUID().toString();
    return preferences.ids().letterCase() == LetterCase.UPPER ? id.toUpperCase(Locale.ROOT) : id;
  }

  private static List<Change> insertHeading(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    Optional<Integer> below = a.option("--below", Values::count);
    Optional<String> other = a.oneOf("--after", "--after-parent", "--above");
    boolean child = a.flag("--child");
    boolean task = a.flag("--task");
    String title = a.required("--title");
    InsertHeading.Place where;
    if (!place.isEntry()) {
      if (below.isPresent() || other.isPresent() || child || task) {
        throw Stopped.wrong("in a file, the heading goes before the first one: give --title only");
      }
      where = new InsertHeading.Place.BeforeFirstHeadline();
    } else if (below.isPresent() == other.isPresent()) {
      throw Stopped.wrong("one of --after, --after-parent, --above and --below is expected");
    } else {
      where =
          switch (other.orElse("")) {
            case "--after" -> new InsertHeading.Place.AfterSubtree();
            case "--after-parent" -> new InsertHeading.Place.AfterParent();
            case "--above" -> new InsertHeading.Place.Above();
            default ->
                new InsertHeading.Place.Below(new EntryText(place).line(below.orElseThrow()));
          };
    }
    if (task && !(where instanceof InsertHeading.Place.AfterSubtree)) {
      throw Stopped.wrong("--task goes with --after");
    }
    return List.of(
        new Change(place, new InsertHeading(where, child, task, title), below.isPresent()));
  }

  private static List<Change> capture(Arguments a, Context c) {
    Optional<String> key = a.option("--template");
    String title = a.required("--title");
    if (key.isPresent()) {
      Template template =
          CaptureTemplates.find(c.preferences(), key.get())
              .orElseThrow(() -> Stopped.wrong("the preferences have no template with this key"));
      return captureByTemplate(a, c, template, title);
    }
    Place place = target(a, c, reference(a));
    CaptureEntry.Target target = captureTarget(a, place);
    CaptureEntry.Position position =
        position(a)
            .orElseGet(() ->
                switch (c.preferences().capture().position()) {
                  case FIRST_CHILD -> CaptureEntry.Position.FIRST;
                  case LAST_CHILD -> CaptureEntry.Position.LAST;
                  case BY_DATE_DESC -> CaptureEntry.Position.BY_DATE_DESC;
                  case ASK -> throw asks(Asked.POSITION, "--position");
                });
    NewEntry entry =
        new NewEntry(
            a.option("--keyword"),
            a.option("--priority"),
            title,
            a.option("--tags", Values::tags).orElse(List.of()),
            a.option("--scheduled", Values::date),
            a.option("--deadline", Values::date),
            properties(a),
            a.text("--body").orElse(""));
    return captured(c, place, new CaptureEntry(target, position, entry));
  }

  private static List<Property> properties(Arguments a) {
    try {
      return a.all("--property").stream().map(Values::property).toList();
    } catch (IllegalArgumentException e) {
      throw Stopped.wrong("wrong value of --property");
    }
  }

  private static List<Change> captured(Context c, Place place, CaptureEntry capture) {
    for (Property property : capture.entry().properties()) {
      if (property.key().equalsIgnoreCase(ID)) {
        c.files().requireUnused(property.value().strip(), Optional.empty());
      }
    }
    return List.of(Change.of(place, capture));
  }

  /** Returns where a new text goes. A file is created only on demand: the path may be a mistake. */
  private static Place target(Arguments a, Context c, String reference) {
    Place place = c.files().target(reference);
    return creating(a, place);
  }

  private static Place creating(Arguments a, Place place) {
    if (a.flag("--create") != place.isNew()) {
      throw Stopped.wrong(
          place.isNew()
              ? "the file does not exist: --create makes it"
              : "--create is for a file that does not exist");
    }
    return place;
  }

  private static CaptureEntry.Target captureTarget(Arguments a, Place place) {
    Optional<LocalDate> day = a.option("--date-tree", Values::day);
    List<String> under = a.all("--under");
    if (place.isEntry()) {
      if (day.isPresent() || !under.isEmpty()) {
        throw Stopped.wrong("--date-tree and --under go with a file");
      }
      return new CaptureEntry.Target.UnderSelected();
    }
    if (day.isPresent()) {
      return new CaptureEntry.Target.InDateTree(day.get(), under);
    }
    return under.isEmpty()
        ? new CaptureEntry.Target.TopLevel()
        : new CaptureEntry.Target.UnderOutline(under);
  }

  private static Optional<CaptureEntry.Position> position(Arguments a) {
    return a.option(
        "--position",
        text ->
            switch (text) {
              case "first" -> CaptureEntry.Position.FIRST;
              case "last" -> CaptureEntry.Position.LAST;
              case "by-date-desc" -> CaptureEntry.Position.BY_DATE_DESC;
              default -> throw new IllegalArgumentException("not a position");
            });
  }

  private static Stopped asks(Asked what, String options) {
    return Stopped.refused("needs input " + what + ": answer with " + options);
  }

  private static List<Change> captureByTemplate(
      Arguments a, Context c, Template template, String title) {
    Set<Asked> asked = CaptureTemplates.asked(c.preferences(), template);
    Optional<Place> selected = Optional.empty();
    Optional<CaptureTemplates.Destination> destination = Optional.empty();
    if (asked.contains(Asked.DESTINATION)) {
      Place place =
          target(
              a, c, a.word().orElseThrow(() -> asks(Asked.DESTINATION, "FILE:LINE, id: or FILE")));
      selected = Optional.of(place);
      destination =
          Optional.of(
              new CaptureTemplates.Destination(
                  place.isEntry()
                      ? Optional.empty()
                      : Optional.of(c.files().root().relativize(place.path()).toString()),
                  captureTarget(a, place)));
    } else if (template.target() instanceof CapturePreferences.Target.UnderSelected) {
      selected = Optional.of(c.files().entry(reference(a)));
    }
    Optional<CaptureEntry.Position> position =
        asked.contains(Asked.POSITION)
            ? Optional.of(position(a).orElseThrow(() -> asks(Asked.POSITION, "--position")))
            : Optional.empty();
    CaptureTemplates.Draft draft =
        CaptureTemplates.fill(
            c.preferences(),
            template,
            c.now().toLocalDate(),
            new CaptureTemplates.Answers(
                title,
                destination,
                position,
                answer(a, asked, Asked.SCHEDULED, "--scheduled"),
                answer(a, asked, Asked.DEADLINE, "--deadline")));
    Place place =
        selected.orElseGet(() -> {
          String path = draft.path().orElseThrow();
          return creating(a, c.files().file(c.files().path(path)));
        });
    return captured(c, place, draft.operation());
  }

  /** Without an answer there is no date, as when the user leaves the field empty. */
  private static Optional<NewEntry.PlannedDate> answer(
      Arguments a, Set<Asked> asked, Asked what, String option) {
    return asked.contains(what) ? a.option(option, Values::date) : Optional.empty();
  }

  private static List<Change> refile(Arguments a, Context c) {
    Place entry = c.files().entry(reference(a));
    Place to = target(a, c, a.required("--to"));
    RefileRules rules = RefileRules.of(c.preferences());
    RefilePlace place =
        switch (a.oneOf("--first", "--last").orElse("")) {
          case "--first" -> RefilePlace.FIRST;
          case "--last" -> RefilePlace.LAST;
          default -> rules.place();
        };
    LogMode log = a.option("--log", Values::logMode).orElse(rules.log());
    NoteInput note = a.note();
    if (!to.isNew() && isSameFile(entry.path(), to.path())) {
      Optional<EntryRef> parent =
          to.isEntry()
              ? Optional.of(EntryRef.capture(to.existing().document(), to.entry()))
              : Optional.empty();
      return List.of(Change.of(entry, new Refile(parent, place, log, note)));
    }
    MovedSubtree moved = MovedSubtree.of(entry.existing(), entry.entry());
    return List.of(
        Change.of(to, new RefileAdd(moved, to.isEntry(), place, log, note)),
        Change.of(entry, new RefileRemove(moved)));
  }

  /** Two paths may lead to one file. */
  static boolean isSameFile(Path one, Path other) {
    try {
      return one.equals(other) || Files.isSameFile(one, other);
    } catch (IOException e) {
      return false;
    }
  }

  private static List<Change> archive(Arguments a, Context c) {
    Place entry = c.files().entry(reference(a));
    return switch (Archiving.of(entry.existing(), entry.entry(), c.home())) {
      case Archiving.InOneFile(Operation operation) -> List.of(Change.of(entry, operation));
      // The operation on the entry gives the same reason.
      case Archiving.Impossible _ -> List.of(Change.of(entry, new ArchiveInFile(c.home())));
      case Archiving.InTwoFiles two -> {
        Place archive = c.files().file(two.archive());
        yield List.of(
            Change.of(archive, two.add(!archive.isNew())), Change.of(entry, two.remove()));
      }
    };
  }

  private static ClockOut clockOut(Arguments a) {
    return new ClockOut(a.option("--end", Values::time), a.note());
  }

  /**
   * One clock runs at a time in all the files, and the operation looks at one: a clock of another
   * file stops there first, in a change that goes with this one. The note is for the clock that
   * stops, if one does; the state of the entry whose clock starts then has none.
   */
  private static List<Change> clockIn(Arguments a, Context c) {
    Place entry = c.files().entry(reference(a));
    List<Place> running = c.files().clocked();
    ClockIn.Answer answer =
        switch (a.oneOf("--close-running", "--cancel-running").orElse("")) {
          case "--close-running" -> new ClockIn.Answer.Close(clockOut(a));
          case "--cancel-running" -> new ClockIn.Answer.Cancel();
          default ->
              running.isEmpty()
                  ? new ClockIn.Answer.Unasked()
                  : switch (c.preferences().clock().whenAnotherRuns()) {
                    case ASK -> new ClockIn.Answer.Unasked();
                    case STOP -> new ClockIn.Answer.Close(clockOut(a));
                    // Not the clock of the entry itself, which goes on, as in the window.
                    case DISCARD ->
                        running.stream().anyMatch(clock -> isSameEntry(clock, entry))
                            ? new ClockIn.Answer.Close(clockOut(a))
                            : new ClockIn.Answer.Cancel();
                  };
        };
    NoteInput note = a.note();
    if (note instanceof NoteInput.Text && answer instanceof ClockIn.Answer.Close) {
      note = new NoteInput.Cancelled();
    }
    if (running.stream().allMatch(place -> place.path().equals(entry.path()))) {
      return List.of(Change.of(entry, new ClockIn(answer, note)));
    }
    if (running.size() > 1) {
      throw Stopped.refused("SEVERAL_RUNNING_CLOCKS: clocks run in several files");
    }
    Operation stop =
        answer
            .operation()
            .orElseThrow(
                () -> Stopped.refused("needs input RUNNING_CLOCK: answer with " + RUNNING_CLOCK));
    return List.of(
        Change.of(running.getFirst(), stop),
        Change.of(entry, new ClockIn(new ClockIn.Answer.Unasked(), note)));
  }

  private static boolean isSameEntry(Place one, Place other) {
    return one.path().equals(other.path()) && one.entry() == other.entry();
  }

  private static List<Change> toggleCheckbox(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    ToggleCheckbox.Change change =
        a.option(
                "--change",
                text ->
                    switch (text) {
                      case "toggle" -> ToggleCheckbox.Change.TOGGLE;
                      case "presence" -> ToggleCheckbox.Change.PRESENCE;
                      case "partial" -> ToggleCheckbox.Change.PARTIAL;
                      default -> throw new IllegalArgumentException("not a change");
                    })
            .orElse(ToggleCheckbox.Change.TOGGLE);
    int line = a.required("--item", Values::count);
    return List.of(
        Change.of(
            place,
            new ToggleCheckbox(new EntryText(place).item(line), change, a.flag("--every-level"))));
  }

  private static List<Change> editBody(Arguments a, Context c) {
    Place place = c.files().place(reference(a));
    boolean subtree = a.flag("--subtree");
    if (subtree && !place.isEntry()) {
      throw Stopped.wrong("--subtree goes with an entry");
    }
    ReplaceBody.Extent extent =
        !place.isEntry()
            ? ReplaceBody.Extent.BEFORE_FIRST_HEADLINE
            : subtree ? ReplaceBody.Extent.SUBTREE : ReplaceBody.Extent.SECTION;
    String before = ReplaceBody.body(place.existing(), Math.max(0, place.entry()), extent);
    return List.of(Change.of(place, new ReplaceBody(extent, before, a.requiredText("--body"))));
  }

  private static List<Change> restoreEntry(Arguments a, Context c) {
    Place place = c.files().file(reference(a));
    Document version = c.files().version(place.path(), a.requiredBytes("--version-file"));
    int line = a.required("--entry", Values::count) - 1;
    int entry =
        OrgDirectory.entryAt(version, line)
            .orElseThrow(() -> Stopped.wrong("this line of the version is not a headline"));
    RestoreEntry restore = new RestoreEntry(version, entry, place.existing().document());
    restore.identifiers().forEach(id -> c.files().requireUnused(id, Optional.empty()));
    return List.of(Change.of(place, restore));
  }

  private static List<Change> createDay(Arguments a, Context c) {
    Place place = target(a, c, reference(a));
    if (place.isEntry()) {
      throw Stopped.wrong("a file is expected, not an entry");
    }
    return List.of(Change.of(place, new CreateDay(a.required("--date", Values::day))));
  }

  private static List<Change> createDayWithProperty(Arguments a, Context c) {
    Place place = target(a, c, reference(a));
    if (place.isEntry()) {
      throw Stopped.wrong("a file is expected, not an entry");
    }
    String key = a.required("--key");
    if (key.equalsIgnoreCase(ID)) {
      throw Stopped.wrong("an identifier is given with ensure-id");
    }
    return List.of(
        Change.of(
            place,
            new CreateDayWithProperty(
                a.required("--date", Values::day), key, a.required("--value"))));
  }

  private static List<Change> createPeriod(Arguments a, Context c) {
    Place place = target(a, c, reference(a));
    if (place.isEntry()) {
      throw Stopped.wrong("a file is expected, not an entry");
    }
    return List.of(
        Change.of(
            place,
            new CreatePeriod(
                a.required("--period", Values::period), a.required("--date", Values::day))));
  }

  private static List<Change> createFile(Arguments a, Context c) {
    Place place = c.files().target(reference(a));
    if (!place.isNew()) {
      throw Stopped.wrong("the file exists");
    }
    return List.of(Change.of(place, new CreateFile(a.requiredText("--body"))));
  }
}
