package orgami.engine.operations;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.CaptureEntry.Position;
import orgami.engine.operations.CaptureEntry.Target;
import orgami.engine.operations.CaseForm.Symbol;
import orgami.engine.operations.InsertHeading.Place;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * F11: {@link InsertHeading}, {@link CaptureEntry}, {@link CaptureTemplates}, {@link CreateDay}.
 */
final class F11Cases implements FeatureCases {
  private static final String TEMPLATES = "org-capture-templates";
  private static final String RESPECT_CONTENT = "org-insert-heading-respect-content";

  /** The headline of a template of Org, without its text. */
  private static final Pattern HEADLINE =
      Pattern.compile("\\* (?:(TODO) )?(?:\\[#(.)\\] )?(.*?)(?: :(\\w+):)?");

  private static final Pattern DATE = Pattern.compile("(\\S+?)(?: (\\d+):(\\d+)-(\\d+):(\\d+))?");

  @Override
  public String feature() {
    return "F11";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        RESPECT_CONTENT,
        (step, _, entry) -> heading(afterOrFirst(entry), false, false, step),
        "org-insert-heading-after-current",
        (step, _, _) -> heading(new Place.AfterSubtree(), false, false, step),
        "org-insert-subheading",
        (step, file, entry) ->
            heading(
                step.prefix().isPresent() ? new Place.AfterSubtree() : below(step, file, entry),
                true,
                false,
                step),
        "org-insert-todo-heading-respect-content",
        (step, _, _) -> heading(new Place.AfterSubtree(), false, true, step),
        // Of the oracle: org-datetree-find-date-create is no command.
        "orgami-oracle-datetree-find-today",
        (step, _, _) -> new CreateDay(step.time().toLocalDate()),
        "orgami-oracle-datetree-find-week",
        (step, _, _) -> new CreatePeriod(NotePeriod.WEEK, step.time().toLocalDate()),
        "orgami-oracle-datetree-find-month",
        (step, _, _) -> new CreatePeriod(NotePeriod.MONTH, step.time().toLocalDate()),
        "orgami-oracle-datetree-find-year",
        (step, _, _) -> new CreatePeriod(NotePeriod.YEAR, step.time().toLocalDate()));
  }

  private static InsertHeading heading(Place place, boolean child, boolean task, Step step) {
    return new InsertHeading(place, child, task, step.type().orElse(""));
  }

  private static Place afterOrFirst(int entry) {
    return entry < 0 ? new Place.BeforeFirstHeadline() : new Place.AfterSubtree();
  }

  /** The command does what its prefix argument, a variable and the place of the cursor say. */
  private static List<FileChange> insertHeading(Step step, CaseFiles files) {
    int entry = files.entry();
    Place place;
    if (files.one().variables().containsKey(RESPECT_CONTENT)) {
      place = new Place.AfterSubtree();
    } else if (step.prefix().filter(List.of(16L)::equals).isPresent()) {
      place = new Place.AfterParent();
    } else if (entry < 0) {
      place = new Place.BeforeFirstHeadline();
    } else {
      place = step.at().isEmpty() ? new Place.Above() : below(step, files.file(), entry);
    }
    return List.of(new FileChange(step.file(), entry, heading(place, false, false, step)));
  }

  /** Emacs puts it in the text of the entry, but for the variable that every case has. */
  private static List<FileChange> insertTaskBelow(Step step, CaseFiles files) {
    if (!files.one().variables().containsKey(RESPECT_CONTENT)) {
      throw new AssertionError("no operation does that");
    }
    return List.of(
        FileChange.onEntry(
            step.file(), files.entry(), heading(new Place.AfterSubtree(), true, true, step)));
  }

  /** Returns the line of the entry at the end of which the cursor is. */
  private static Place below(Step step, OrgFile file, int entry) {
    if (step.at().isEmpty()) {
      return new Place.Below(0);
    }
    String text = step.at().get().replace("|", "");
    SourceText source = file.document().source();
    var own = file.document().allEntries().get(entry).ownSpan();
    int found = source.text(own).indexOf(text) + own.start();
    int line = source.positionAt(found).line();
    if (!source.text().startsWith(text, source.lineContentEnd(line) - text.length())
        && !source
            .text()
            .startsWith(text + "\r", source.lineContentEnd(line) - text.length() - 1)) {
      throw new AssertionError("the cursor is not at the end of a line");
    }
    return new Place.Below(line - source.positionAt(own.start()).line());
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "org-capture",
        F11Cases::capture,
        "org-insert-heading",
        F11Cases::insertHeading,
        "org-insert-todo-subheading",
        F11Cases::insertTaskBelow);
  }

  private static List<FileChange> capture(Step step, CaseFiles files) {
    Object templates = files.one().variables().get(TEMPLATES);
    if (templates != null) {
      return List.of(ofOrg((List<?>) ((List<?>) templates).getFirst(), step, files));
    }
    Preferences preferences = files.preferences();
    Template template = CaptureTemplates.find(preferences, step.text(1)).orElseThrow();
    LocalDate today = step.time().toLocalDate();
    CaptureTemplates.Draft draft =
        CaptureTemplates.fill(preferences, template, today, answers(template, step));
    return List.of(
        draft.path().isPresent()
            ? FileChange.onFile(draft.path().get(), draft.operation())
            : FileChange.onEntry(step.file(), files.entry(), draft.operation()));
  }

  /** Emacs asks for the title, then for the dates in the order in which they are written. */
  private static CaptureTemplates.Answers answers(Template template, Step step) {
    List<String> typed =
        new ArrayList<>(
            Arrays.stream((step.input().orElse("") + " ").split("RET "))
                .map(text -> text.replace(" ", "").replace("SPC", " "))
                .toList());
    typed.addAll(List.of("", "", ""));
    int next = 1;
    Optional<NewEntry.PlannedDate> deadline = Optional.empty();
    if (template.deadline() == CapturePreferences.DateChoice.ASK) {
      deadline = Optional.of(when(typed.get(next++), step.time()));
    }
    Optional<NewEntry.PlannedDate> scheduled = Optional.empty();
    if (template.scheduled() == CapturePreferences.DateChoice.ASK) {
      scheduled = Optional.of(when(typed.get(next), step.time()));
    }
    return new CaptureTemplates.Answers(
        typed.getFirst(), Optional.empty(), Optional.empty(), scheduled, deadline);
  }

  private static NewEntry.PlannedDate when(String typed, LocalDateTime now) {
    if (typed.isEmpty()) {
      return day(now.toLocalDate());
    }
    Matcher parts = DATE.matcher(typed);
    if (!parts.matches()) {
      throw new AssertionError("not a date");
    }
    LocalDate date = LocalDate.parse(parts.group(1));
    return parts.group(2) == null
        ? day(date)
        : NewEntry.PlannedDate.of(
            new When(
                OrgDate.of(date),
                Optional.of(time(parts.group(2), parts.group(3))),
                Optional.of(time(parts.group(4), parts.group(5)))));
  }

  private static NewEntry.PlannedDate day(LocalDate date) {
    return NewEntry.PlannedDate.of(When.day(OrgDate.of(date)));
  }

  private static ClockTime time(String hour, String minute) {
    return new ClockTime(Integer.parseInt(hour), Integer.parseInt(minute));
  }

  /** A template of Org, for what no preference says. */
  private static FileChange ofOrg(List<?> template, Step step, CaseFiles files) {
    List<?> target = (List<?>) template.get(3);
    Position position = template.contains(new Symbol(":prepend")) ? Position.FIRST : Position.LAST;
    String[] text = ((String) template.get(4)).split("\n", 2);
    Matcher line = HEADLINE.matcher(text[0]);
    if (!line.matches()) {
      throw new AssertionError("not a headline");
    }
    NewEntry entry =
        new NewEntry(
            Optional.ofNullable(line.group(1)),
            Optional.ofNullable(line.group(2)),
            line.group(3),
            line.group(4) == null ? List.of() : List.of(line.group(4)),
            Optional.empty(),
            Optional.empty(),
            List.of(),
            text.length == 1 ? "" : stamped(text[1], step.time()));
    if (((Symbol) target.getFirst()).name().equals("id")) {
      String file = "target.org";
      List<EntryInfo> entries = FileOutline.of(files.file(file)).entries();
      for (int i = 0; i < entries.size(); i++) {
        if (entries.get(i).ownProperty("ID").filter(id -> id.text().equals("p")).isPresent()) {
          return FileChange.onEntry(
              file, i, new CaptureEntry(new Target.UnderSelected(), position, entry));
        }
      }
      throw new AssertionError("no entry with that identifier");
    }
    List<String> titles =
        target.subList(2, target.size()).stream().map(String.class::cast).toList();
    return FileChange.onFile(
        (String) target.get(1), new CaptureEntry(new Target.UnderOutline(titles), position, entry));
  }

  /** The placeholders of Org for dates are no part of the preferences: their text is. */
  private static String stamped(String text, LocalDateTime now) {
    String day = now.format(DateTimeFormatter.ofPattern("uuuu-MM-dd EEE", Locale.ENGLISH));
    String minute = now.format(DateTimeFormatter.ofPattern("uuuu-MM-dd EEE HH:mm", Locale.ENGLISH));
    return text.replace("%t", "<" + day + ">")
        .replace("%T", "<" + minute + ">")
        .replace("%u", "[" + day + "]")
        .replace("%U", "[" + minute + "]");
  }

  @Override
  public Set<String> variables() {
    // The files of the agenda are where Org looks for an identifier.
    return Set.of(TEMPLATES, RESPECT_CONTENT, "org-agenda-files");
  }

  @Override
  public Map<String, Deviation> deviations() {
    // Emacs writes the heading at the end of the line of text above it.
    Deviation joined = Deviation.refuses(Refusal.NO_LINE_FOR_HEADING);
    // Emacs counts the child as a sibling of the entry: the cookie of the grandparent is updated.
    Map<String, String> ofParent =
        Map.of(
            OperationCase.INPUT,
            "* Plan [0/1]\n** TODO Walk [0/2]\n*** TODO Child\n*** TODO New\n");
    return Map.of(
        "heading-todo-child",
        new Deviation(
            Map.of("org-defaults", ofParent, "sample-preferences", ofParent),
            Optional.empty(),
            true),
        "capture-headline-created",
        Deviation.refuses(Refusal.TARGET_NOT_FOUND),
        // Emacs makes a task of the headline above.
        "capture-datetree-tab-after-keyword",
        Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY),
        "datetree-create-tab-after-keyword",
        Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY),
        "heading-before-first-headline-blank-always",
        joined,
        "heading-file-without-headline-blank-always",
        joined);
  }

  @Override
  public Map<String, String> notReplayed() {
    String split = "cuts a line at the cursor: an edit of a text, not the insertion of a heading";
    return Map.of(
        "capture-empty-lines",
        "no preference has the blank lines of one template",
        "heading-middle-of-text",
        split,
        "heading-middle-of-title",
        split);
  }

  /** The entry or the date tree goes to the end of the file, or the blank lines there count. */
  private static final Set<String> AT_THE_END =
      Set.of(
          "capture-datetree-blank-always",
          "capture-datetree-blank-never-spaced",
          "capture-datetree-blank-start",
          "capture-datetree-day-after",
          "capture-datetree-day-before-spaced-last",
          "capture-datetree-day-without-name",
          "capture-datetree-hostile-block",
          "capture-datetree-month-after",
          "capture-datetree-odd-levels",
          "capture-datetree-preamble-only",
          "capture-top-level-blank-end",
          "capture-then-schedule-adapt-indentation",
          "capture-then-schedule-top-level",
          "capture-top-level-last",
          "capture-top-level-last-blank-always-spaced",
          "capture-top-level-last-spaced",
          "datetree-create-blank-always",
          "datetree-create-blank-never-spaced",
          "datetree-create-blank-start",
          "datetree-create-crlf",
          "datetree-create-day-after",
          "datetree-create-day-without-name",
          "datetree-create-empty-file",
          "datetree-create-hostile-block",
          "datetree-create-month-after",
          "datetree-create-no-final-newline",
          "datetree-create-odd-levels",
          "datetree-create-preamble-only",
          "datetree-create-tab-after-keyword",
          "datetree-create-year-after",
          "datetree-period-month-new",
          "datetree-period-week-of-next-year",
          "datetree-period-year-property",
          "heading-after-subtree-last-blank-no-final-newline",
          "heading-file-without-headline-blank-end");

  /** A new line is the same as one of the file, which the check of the endings takes it for. */
  private static final Set<String> SAME_LINES =
      Set.of("capture-datetree-month-exists-elsewhere", "capture-datetree-two-years-unsorted");

  /** The first headline or the start of the file is the place, or decides on the blank line. */
  private static final Set<String> AT_THE_START =
      Set.of(
          "datetree-create-blank-always-following",
          "datetree-create-empty-file",
          "datetree-create-year-before",
          "datetree-create-year-before-spaced",
          "heading-after-subtree-first-of-file-spaced",
          "heading-start-of-headline-first-of-file");

  /** The new heading is directly below the text of the entry, or is its first child. */
  private static final Set<String> UNDER_THE_TEXT =
      Set.of(
          "capture-selected",
          "heading-after-subtree-blank-only-after",
          "heading-after-subtree-blank-only-before",
          "heading-after-subtree-first-of-file",
          "heading-after-subtree-first-of-file-spaced",
          "heading-after-subtree-last",
          "heading-after-subtree-last-blank-end",
          "heading-after-subtree-two-blanks",
          "heading-byte-order-mark",
          "heading-hostile-block",
          "heading-start-of-headline-first-of-file",
          "heading-todo-cookie",
          "heading-todo-second-keyword");

  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return switch (variant) {
      case CRLF, NO_FINAL_NEWLINE, BYTE_ORDER_MARK -> true;
      case MIXED -> !AT_THE_END.contains(one.name());
      case MIXED_CARRIAGE_RETURNS ->
          !AT_THE_END.contains(one.name()) && !SAME_LINES.contains(one.name());
    };
  }

  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    // Without an entry, the heading goes before the first headline or to the end of the file.
    boolean ofFile = one.name().startsWith("heading-") && one.steps().getFirst().target().isEmpty();
    return switch (neighbours) {
      case BEFORE -> !ofFile && !AT_THE_START.contains(one.name());
      case AFTER ->
          !(ofFile && one.input().lines().noneMatch(line -> line.startsWith("* ")))
              && !AT_THE_END.contains(one.name());
      case INSIDE -> !UNDER_THE_TEXT.contains(one.name());
    };
  }

  private static final String[] TITLES = {"New", "", "New [/] [%]", "a\tb", "TODO x", "x :a:", "b"};
  private static final String[] BODIES = {
    "",
    "Text.",
    "",
    "- [X] a\n- [ ] b [/]\n",
    "\n\tText.\n\n",
    "* Sub :x:\nText.\n** Deep",
    ":a:",
    "#+begin_src org\n* no\n#+end_src",
    "SCHEDULED: <2024-02-29 Thu>",
    "[1/2] text",
    "[fn:1] note"
  };

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new CreateDay(LocalDate.of(2023 + random.nextInt(3), 2, 27)),
        (random, _, _) ->
            new CreatePeriod(
                NotePeriod.values()[random.nextInt(3)],
                LocalDate.of(2023 + random.nextInt(3), 2, 27)),
        (random, _, _) ->
            new InsertHeading(place(random), false, false, F08Cases.any(random, TITLES)),
        (random, _, _) ->
            new InsertHeading(
                random.nextBoolean()
                    ? new Place.AfterSubtree()
                    : new Place.Below(random.nextInt(3)),
                true,
                false,
                "New"),
        (random, _, _) ->
            new InsertHeading(new Place.AfterSubtree(), random.nextBoolean(), true, "New"),
        (random, file, _) ->
            new CaptureEntry(
                target(random, file),
                Position.values()[random.nextInt(Position.values().length)],
                entry(random)));
  }

  private static Place place(Random random) {
    return switch (random.nextInt(5)) {
      case 0 -> new Place.AfterSubtree();
      case 1 -> new Place.AfterParent();
      case 2 -> new Place.Above();
      case 3 -> new Place.Below(random.nextInt(4));
      default -> new Place.BeforeFirstHeadline();
    };
  }

  private static Target target(Random random, OrgFile file) {
    return switch (random.nextInt(4)) {
      case 0 -> new Target.TopLevel();
      case 1 -> new Target.UnderSelected();
      case 2 ->
          new Target.InDateTree(
              LocalDate.of(2024, 2, 29), random.nextInt(4) == 0 ? List.of("a") : List.of());
      default -> {
        List<EntryInfo> entries = FileOutline.of(file).entries();
        EntryInfo one = entries.get(random.nextInt(entries.size()));
        List<String> titles = new ArrayList<>(one.outlinePath());
        titles.add(one.title());
        yield new Target.UnderOutline(titles);
      }
    };
  }

  private static NewEntry entry(Random random) {
    Optional<NewEntry.PlannedDate> date =
        random.nextInt(3) == 0
            ? Optional.of(day(LocalDate.of(2026, 1, 1 + random.nextInt(9))))
            : Optional.empty();
    return new NewEntry(
        random.nextBoolean() ? Optional.of("TODO") : Optional.empty(),
        random.nextInt(4) == 0 ? Optional.of("A") : Optional.empty(),
        F08Cases.any(random, TITLES),
        random.nextBoolean() ? List.of("a", "b") : List.of(),
        date,
        random.nextInt(4) == 0 ? date : Optional.empty(),
        random.nextInt(3) == 0 ? List.of(new Property("K", "v"), new Property("A", "")) : List.of(),
        F08Cases.any(random, BODIES));
  }
}
