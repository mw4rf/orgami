package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.free;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.engine.preferences.JournalPreferences;
import orgami.engine.preferences.LinkPreferences;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.PagePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceWord;

/**
 * Notes: the table {@code [notes]} with those of the periods and {@code [[notes.kind]]}, and the
 * key of {@code [ids]} on links; {@code [links]}, {@code [ui.page]} and {@code [ui.journal]} with
 * {@code [[ui.journal.section]]}. What the Journal alone does with the notes of the days is on its
 * page.
 */
final class NotesPages {
  private static final NotePreferences NOTES = NONE.notes();

  private NotesPages() {}

  static List<Page> pages() {
    return List.of(notes(), daily(), journal(), periodic(), kinds(), shown(), links());
  }

  private static Page notes() {
    return Page.of(
        Category.NOTES,
        "notes/notes",
        Block.of(
            "folders", Field.lines("notes.roots", NOTES.roots()).withOrg("org-roam-directory")),
        Block.of(
            "new",
            Field.lines("notes.new_note_template", NOTES.newNoteTemplate()),
            Field.flag("notes.file_id", NOTES.fileId()),
            Field.text("notes.file_name", NOTES.fileName()),
            Field.choice(
                "notes.slug_separator",
                "slug_separator",
                NotePreferences.SlugSeparator.values(),
                NOTES.slugSeparator())));
  }

  private static Page daily() {
    NotePreferences.Daily defaults = NOTES.daily();
    return Page.of(
        Category.NOTES,
        "notes/daily",
        Block.of(
            "files",
            Field.choice(
                "notes.daily.mode", "daily", NotePreferences.DailyMode.values(), defaults.mode()),
            Field.text("notes.daily.directory", defaults.directory())
                .withOrg("org-roam-dailies-directory"),
            Field.text("notes.daily.file_name", defaults.fileName()),
            Field.lines("notes.daily.template", defaults.template()),
            Field.text("notes.daily.datetree_file", defaults.datetreeFile()),
            Field.lines("notes.daily.also_named", defaults.alsoNamed())),
        Block.of(
            "entries",
            Field.text("notes.daily.entry", defaults.entry()),
            Field.choice(
                "notes.daily.entry_under",
                "entry_under",
                NotePreferences.EntryUnder.values(),
                defaults.entryUnder()),
            Field.choice(
                "notes.daily.tasks",
                "day_tasks",
                NotePreferences.DayTasks.values(),
                defaults.tasks()),
            Field.whole("notes.daily.preview_lines", defaults.previewLines())));
  }

  private static Page periodic() {
    return Page.of(
        Category.NOTES,
        "notes/periodic",
        Block.of("week", periodic(NotePeriod.WEEK)),
        Block.of("month", periodic(NotePeriod.MONTH)),
        Block.of("year", periodic(NotePeriod.YEAR)));
  }

  private static Field[] periodic(NotePeriod period) {
    NotePreferences.Periodic defaults = NOTES.of(period);
    String path = "notes." + period.word() + ".";
    return new Field[] {
      Field.choice(path + "mode", "period", NotePreferences.PeriodMode.values(), defaults.mode()),
      Field.text(path + "directory", defaults.directory()),
      Field.text(path + "file_name", defaults.fileName()),
      Field.lines(path + "template", defaults.template()),
      Field.text(path + "datetree_file", defaults.datetreeFile()),
      Field.lines(path + "also_named", defaults.alsoNamed())
    };
  }

  private static Page kinds() {
    return Page.of(
        Category.NOTES,
        "notes/kinds",
        Block.of(
            "kinds",
            ItemList.Kind.of(
                "note-kind",
                "notes.kind",
                (item, _) -> text(item, "name"),
                context ->
                    table(
                        "name",
                        free(
                            context.messages().text("preferences.new.note-kind"),
                            context.store().items(PreferencePath.of("notes", "kind")).stream()
                                .map(item -> text(item, "name"))
                                .collect(Collectors.toSet()))),
                Field.text("notes.kind.name", "").asRequired(),
                Field.text("notes.kind.directory", ""),
                // Without them they are those of all new notes, whatever these are now.
                Field.text("notes.kind.file_name", ""),
                Field.lines("notes.kind.template", List.of()))));
  }

  private static Page shown() {
    PagePreferences page = NONE.ui().page();
    return Page.of(
        Category.NOTES,
        "notes/pages",
        Block.of(
            "page",
            Field.of(
                "ui.page.facts",
                new Field.Checks("page-facts", Field.words(PagePreferences.Fact.values())),
                page.facts().stream().map(PagePreferences.Fact::word).toList()),
            Field.choice(
                    "ui.page.sections",
                    "page-sections",
                    PagePreferences.Sections.values(),
                    page.sections())
                .withOrg("org-startup-folded"),
            Field.flag("ui.page.keep_line_breaks", page.keepLineBreaks()),
            Field.whole("ui.page.text_width", page.textWidth()),
            Field.flag("ui.page.links_here", page.linksHere())));
  }

  private static Page journal() {
    JournalPreferences journal = NONE.ui().journal();
    NotePreferences.Daily daily = NOTES.daily();
    return Page.of(
        Category.NOTES,
        "notes/journal",
        Block.of(
            "day",
            Field.of(
                "ui.journal.parts",
                new Field.Order(
                    "journal-parts",
                    Field.words(JournalPreferences.NamedPart.values()),
                    NotesPages::sections),
                journal.parts().stream().map(PreferenceWord::word).toList()),
            Field.text("ui.journal.under_way", journal.underWay().orElse("")),
            Field.choice(
                "ui.journal.scheduled_before_deadline",
                "scheduled-before-deadline",
                JournalPreferences.ScheduledBeforeDeadline.values(),
                journal.scheduledBeforeDeadline()),
            Field.of(
                "ui.journal.done",
                new Field.Checks("journal-done", Field.words(JournalPreferences.Done.values())),
                journal.done().stream().map(PreferenceWord::word).toList()),
            Field.choice(
                "ui.journal.line_detail",
                "line-detail",
                JournalPreferences.LineDetail.values(),
                journal.lineDetail())),
        Block.of(
            "sections",
            ItemList.Kind.of(
                "journal-section",
                "ui.journal.section",
                (item, _) -> text(item, "name"),
                context ->
                    table(
                        "name",
                        free(
                            context.messages().text("preferences.new.journal-section"),
                            Set.copyOf(sections(context))),
                        "query",
                        "todo:active"),
                Field.text("journal-section.name", "").asRequired(),
                Field.text("journal-section.query", "").asRequired(),
                Field.choice(
                    "journal-section.on",
                    "journal-section-on",
                    JournalPreferences.On.values(),
                    JournalPreferences.On.TODAY))),
        Block.of(
            "note",
            Field.choice(
                "notes.daily.carry_over",
                "carry-over",
                NotePreferences.CarryOver.values(),
                daily.carryOver()),
            Field.whole("notes.daily.carry_over_days", daily.carryOverDays()),
            Field.words("notes.daily.properties", daily.properties())),
        Block.of(
            "under",
            Field.of(
                "ui.journal.linked",
                new Field.Checks("journal-linked", Field.words(JournalPreferences.Linked.values())),
                journal.linked().stream().map(PreferenceWord::word).toList()),
            Field.flag("ui.journal.on_this_day", journal.onThisDay())),
        Block.of(
            "reading",
            Field.choice(
                "ui.journal.stream_order",
                "stream-order",
                JournalPreferences.StreamOrder.values(),
                journal.streamOrder())));
  }

  /** Returns the names of the parts that the user has declared. */
  private static List<String> sections(Context context) {
    List<String> ofOrgami = Field.words(JournalPreferences.NamedPart.values());
    return context.store().items(PreferencePath.of("ui", "journal", "section")).stream()
        .map(item -> text(item, "name"))
        // A file with problems is shown too.
        .filter(name -> !name.isBlank() && !ofOrgami.contains(name))
        .distinct()
        .toList();
  }

  private static Page links() {
    LinkPreferences links = NONE.links();
    return Page.of(
        Category.NOTES,
        "notes/links",
        Block.of(
            "new",
            Field.flag("ids.link_with_id", NONE.ids().linkWithId())
                .withOrg("org-id-link-to-org-use-id"),
            Field.choice(
                    "links.file_paths",
                    "file-paths",
                    LinkPreferences.FilePaths.values(),
                    links.filePaths())
                .withOrg("org-link-file-path-type")),
        Block.of(
            "lists",
            Field.whole("links.shown", links.shown()),
            Field.flag("links.mentions", links.mentions()),
            Field.whole("links.mentions_shown", links.mentionsShown())));
  }
}
