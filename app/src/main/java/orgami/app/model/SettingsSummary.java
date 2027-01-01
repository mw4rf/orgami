package orgami.app.model;

import java.util.List;
import java.util.stream.Stream;
import orgami.app.model.DiagnosticFacts.Fact;
import orgami.engine.preferences.Preferences;
import orgami.store.LogValue;

/**
 * What the preferences are like, without what the user has written in them: whether each section is
 * that of orgami, how many things it has, and the values that are words of orgami itself. Names,
 * queries and texts are only counted; a path is there or not.
 */
public final class SettingsSummary {
  private static final Preferences STANDARD = Preferences.DEFAULTS;

  /**
   * A section of the preferences.
   *
   * @param name as in the preferences file
   */
  public record Section(String name, boolean isDefault, List<Fact> facts) {
    public Section {
      facts = List.copyOf(facts);
    }
  }

  private enum Given {
    DEFAULT,
    SET
  }

  private SettingsSummary() {}

  /** Returns every section, in the order of {@link Preferences}. */
  public static List<Section> of(Preferences given) {
    return List.of(
        section(
            "workspace",
            given.workspace(),
            STANDARD.workspace(),
            count("roots", given.workspace().roots()),
            given("roots_path", given.workspace().roots(), STANDARD.workspace().roots()),
            count("areas", given.workspace().areas()),
            count("include", given.workspace().include()),
            count("exclude", given.workspace().exclude()),
            count("archives", given.workspace().archives()),
            flag("watch", given.workspace().watch()),
            Fact.of("poll_seconds", given.workspace().pollSeconds()),
            Fact.of("verify_minutes", given.workspace().verifyMinutes())),
        section(
            "todo",
            given.todo(),
            STANDARD.todo(),
            count("sequences", given.todo().sequences()),
            Fact.of(
                "keywords",
                given.todo().sequences().stream()
                    .mapToInt(sequence -> sequence.active().size() + sequence.done().size())
                    .sum()),
            given(
                "repeat_to_state", given.todo().repeatToState(), STANDARD.todo().repeatToState())),
        section(
            "checkboxes",
            given.checkboxes(),
            STANDARD.checkboxes(),
            flag("hierarchical", given.checkboxes().hierarchical())),
        section(
            "tags",
            given.tags(),
            STANDARD.tags(),
            Fact.of(
                "tags",
                Stream.concat(
                        given.tags().persistent().stream(),
                        given.tags().groups().stream().flatMap(group -> group.all().stream()))
                    .distinct()
                    .count()),
            count("groups", given.tags().groups()),
            flag("inherit", given.tags().inherit())),
        section("priorities", given.priorities(), STANDARD.priorities()),
        section(
            "log",
            given.log(),
            STANDARD.log(),
            code("done", given.log().done()),
            given("into_drawer", given.log().intoDrawer(), STANDARD.log().intoDrawer()),
            code("reschedule", given.log().reschedule()),
            code("redeadline", given.log().redeadline()),
            code("repeat", given.log().repeat()),
            flag("states_order_reversed", given.log().statesOrderReversed()),
            given(
                "clock_into_drawer",
                given.log().clockIntoDrawer(),
                STANDARD.log().clockIntoDrawer()),
            code("refile", given.log().refile()),
            flag("clock_out_note", given.log().clockOutNote()),
            flag("done_with_time", given.log().doneWithTime()),
            flag("keep_closed", given.log().keepClosed())),
        section(
            "clock",
            given.clock(),
            STANDARD.clock(),
            code("when_another_runs", given.clock().whenAnotherRuns()),
            flag("remove_zero", given.clock().removeZero()),
            Fact.of("rounding_minutes", given.clock().roundingMinutes()),
            flag("out_when_done", given.clock().outWhenDone()),
            // A keyword is a word of the user.
            given("in_state", given.clock().inState(), STANDARD.clock().inState()),
            given("out_state", given.clock().outState(), STANDARD.clock().outState()),
            code("at_quit", given.clock().atQuit())),
        section(
            "format",
            given.format(),
            STANDARD.format(),
            code("blank_before_new_entry", given.format().blankBeforeNewEntry()),
            flag("adapt_indentation", given.format().adaptIndentation()),
            code("duration_display", given.format().durationDisplay())),
        section(
            "durations",
            given.durations(),
            STANDARD.durations(),
            Fact.of("hours_per_day", given.durations().hoursPerDay()),
            Fact.of("days_per_week", given.durations().daysPerWeek())),
        section(
            "ids",
            given.ids(),
            STANDARD.ids(),
            code("ensure", given.ids().ensure()),
            code("case", given.ids().letterCase()),
            flag("link_with_id", given.ids().linkWithId())),
        section(
            "startup",
            given.startup(),
            STANDARD.startup(),
            code("folded", given.startup().folded())),
        section(
            "dates",
            given.dates(),
            STANDARD.dates(),
            code("format", given.dates().format()),
            code("clock", given.dates().clock()),
            flag("relative", given.dates().relative()),
            Fact.of("past_days_counted", given.dates().pastDaysCounted()),
            flag("prefer_future", given.dates().preferFuture()),
            code("start_on", given.dates().startOn()),
            count("shortcuts", given.dates().shortcuts())),
        section(
            "property",
            given.properties(),
            STANDARD.properties(),
            count("properties", given.properties())),
        section(
            "agenda",
            given.agenda(),
            STANDARD.agenda(),
            flag("skip_scheduled_if_done", given.agenda().skipScheduledIfDone()),
            flag("skip_deadline_if_done", given.agenda().skipDeadlineIfDone()),
            flag("skip_timestamp_if_done", given.agenda().skipTimestampIfDone()),
            Fact.of("scheduled_past_days", given.agenda().scheduledPastDays()),
            Fact.of("deadline_past_days", given.agenda().deadlinePastDays()),
            given(
                "future_repeats",
                given.agenda().futureRepeats(),
                STANDARD.agenda().futureRepeats()),
            given(
                "skip_scheduled_if_deadline_is_shown",
                given.agenda().scheduledBesideDeadline(),
                STANDARD.agenda().scheduledBesideDeadline()),
            given(
                "skip_deadline_warning_if_scheduled",
                given.agenda().warningIfScheduled(),
                STANDARD.agenda().warningIfScheduled()),
            flag("untimed_last", given.agenda().untimedLast()),
            flag("inactive_timestamps", given.agenda().inactiveTimestamps()),
            flag("time_in_headline", given.agenda().timeInHeadline()),
            Fact.of("under_way_minutes", given.agenda().underWayMinutes()),
            // Its words are words of Org that a file can have: only whether it was chosen.
            given("color_by", given.agenda().colorBy(), STANDARD.agenda().colorBy()),
            Fact.of("category_color", given.agenda().categoryColors().size()),
            given(
                "habit_past_days",
                given.agenda().habit().pastDays(),
                STANDARD.agenda().habit().pastDays())),
        section("view", given.views(), STANDARD.views(), count("views", given.views())),
        section(
            "lists",
            given.lists(),
            STANDARD.lists(),
            code("tags", given.lists().tags()),
            flag("show_category", given.lists().showCategory()),
            flag("show_priority", given.lists().showPriority()),
            count("dates", given.lists().dates()),
            code("done_style", given.lists().doneStyle()),
            code("keyword_click", given.lists().keywordClick()),
            code("open_in", given.lists().openIn()),
            code("open_with", given.lists().openWith()),
            count("default_sort", given.lists().defaultSort()),
            given("soon_days", given.lists().soonDays(), STANDARD.lists().soonDays()),
            flag("habit_graph", given.lists().habitGraph()),
            flag("sticky_titles", given.lists().stickyTitles())),
        section(
            "search",
            given.search(),
            STANDARD.search(),
            given("group_by", given.search().groupBy(), STANDARD.search().groupBy()),
            code("kind", given.search().kind()),
            flag("preview", given.search().preview()),
            code("case", given.search().letterCase()),
            flag("ignore_accents", given.search().ignoreAccents())),
        section(
            "command_palette",
            given.commandPalette(),
            STANDARD.commandPalette(),
            Fact.of("rows", given.commandPalette().rows()),
            count("show", given.commandPalette().show())),
        section(
            "edit",
            given.edit(),
            STANDARD.edit(),
            Fact.of("undo_levels", given.edit().undoLevels()),
            code("confirm_delete", given.edit().confirmDelete())),
        section(
            "projects",
            given.projects(),
            STANDARD.projects(),
            given("match", given.projects().match(), STANDARD.projects().match()),
            count("next_keywords", given.projects().nextKeywords()),
            count("next_tags", given.projects().nextTags())),
        section(
            "capture",
            given.capture(),
            STANDARD.capture(),
            code("position", given.capture().position()),
            code("asked_position", given.capture().askedPosition()),
            given(
                "default_template",
                given.capture().defaultTemplate(),
                STANDARD.capture().defaultTemplate()),
            given(
                "default_keyword",
                given.capture().defaultKeyword(),
                STANDARD.capture().defaultKeyword()),
            count("default_tags", given.capture().defaultTags()),
            code("suggest", given.capture().suggest()),
            Fact.of("recent_count", given.capture().recentCount()),
            code("after", given.capture().after()),
            flag("keep_draft", given.capture().keepDraft()),
            flag("show_preview", given.capture().showPreview()),
            count("templates", given.capture().templates())),
        section(
            "refile",
            given.refile(),
            STANDARD.refile(),
            count("targets", given.refile().targets()),
            code("position", given.refile().position()),
            code("show_path", given.refile().showPath()),
            Fact.of("recent_count", given.refile().recentCount()),
            flag("done_headings", given.refile().doneHeadings()),
            flag("remember_recent", given.refile().rememberRecent())),
        section(
            "archive",
            given.archive(),
            STANDARD.archive(),
            given("location", given.archive().location(), STANDARD.archive().location()),
            count("context", given.archive().context()),
            flag("mark_done", given.archive().markDone()),
            code("inherited_tags", given.archive().inheritedTags()),
            flag("newest_first", given.archive().newestFirst()),
            flag("file_header", given.archive().fileHeader())),
        section(
            "attach",
            given.attach(),
            STANDARD.attach(),
            given("directory", given.attach().directory(), STANDARD.attach().directory()),
            count("open_extensions", given.attach().openExtensions())),
        section(
            "notes",
            given.notes(),
            STANDARD.notes(),
            count("roots", given.notes().roots()),
            flag("file_id", given.notes().fileId()),
            count("kind", given.notes().kinds()),
            code("daily", given.notes().daily().mode()),
            code("tasks", given.notes().daily().tasks()),
            code("daily_carry_over", given.notes().daily().carryOver()),
            Fact.of("daily_carry_over_days", given.notes().daily().carryOverDays()),
            count("daily_properties", given.notes().daily().properties()),
            code("weekly", given.notes().weekly().mode()),
            code("monthly", given.notes().monthly().mode()),
            code("yearly", given.notes().yearly().mode())),
        section(
            "links",
            given.links(),
            STANDARD.links(),
            code("file_paths", given.links().filePaths()),
            flag("mentions", given.links().mentions()),
            Fact.of("mentions_shown", given.links().mentionsShown()),
            Fact.of("shown", given.links().shown())),
        section(
            "reminder",
            given.reminders(),
            STANDARD.reminders(),
            count("reminders", given.reminders())),
        section(
            "notifications",
            given.notifications(),
            STANDARD.notifications(),
            flag("show_title", given.notifications().showTitle()),
            flag("sound", given.notifications().sound()),
            flag("banner", given.notifications().banner()),
            Fact.of("missed_days", given.notifications().missedDays()),
            Fact.of("most_at_once", given.notifications().mostAtOnce()),
            given(
                "quiet_hours",
                given.notifications().quietHours(),
                STANDARD.notifications().quietHours()),
            count("snooze", given.notifications().snooze())),
        section(
            "menu_bar",
            given.menuBar(),
            STANDARD.menuBar(),
            count("show", given.menuBar().show()),
            Fact.of("items", given.menuBar().items()),
            Fact.of("title_length", given.menuBar().titleLength()),
            given("view", given.menuBar().view(), STANDARD.menuBar().view())),
        section(
            "git",
            given.git(),
            STANDARD.git(),
            flag("enabled", given.git().enabled()),
            given("repository", given.git().repository(), STANDARD.git().repository()),
            given("executable", given.git().executable(), STANDARD.git().executable()),
            code("environment", given.git().environment()),
            code("commit", given.git().commit()),
            Fact.of("commit_idle_minutes", given.git().commitIdleMinutes()),
            code("sync", given.git().sync()),
            Fact.of("fetch_minutes", given.git().fetchMinutes()),
            Fact.of("quit_seconds", given.git().quitSeconds()),
            flag("pull", given.git().pull()),
            flag("push", given.git().push()),
            given("commit_message", given.git().commitMessage(), STANDARD.git().commitMessage())),
        section(
            "history",
            given.history(),
            STANDARD.history(),
            flag("backups", given.history().backups()),
            code("compare", given.history().compare()),
            Fact.of("entry_versions", given.history().entryVersions()),
            Fact.of("search_results", given.history().searchResults())),
        section(
            "ical",
            given.ical(),
            STANDARD.ical(),
            flag("enabled", given.ical().enabled()),
            given("output", given.ical().output(), STANDARD.ical().output()),
            given("include", given.ical().include(), STANDARD.ical().include()),
            flag("include_holidays", given.ical().includeHolidays()),
            count("dates", given.ical().dates()),
            given(
                "scheduled_prefix",
                given.ical().scheduledPrefix(),
                STANDARD.ical().scheduledPrefix()),
            given(
                "deadline_prefix", given.ical().deadlinePrefix(), STANDARD.ical().deadlinePrefix()),
            count("categories", given.ical().categories()),
            Fact.of("horizon_days", given.ical().horizonDays()),
            Fact.of("alarm_minutes", given.ical().alarmMinutes()),
            flag("description", given.ical().description())),
        section(
            "report",
            given.report(),
            STANDARD.report(),
            code("csv_separator", given.report().csvSeparator()),
            flag("csv_byte_order_mark", given.report().csvByteOrderMark())),
        section(
            "calendar",
            given.calendar(),
            STANDARD.calendar(),
            flag("system_events", given.calendar().systemEvents()),
            flag("system_reminders", given.calendar().systemReminders()),
            // Only how many: the names are those of the user's calendars.
            count("system_calendars", given.calendar().systemCalendars()),
            count("ics", given.calendar().ics()),
            count("hidden_calendars", given.calendar().hiddenCalendars()),
            flag("merge_duplicates", given.calendar().mergeDuplicates()),
            flag("all_day_events", given.calendar().allDayEvents()),
            flag("events_in_lists", given.calendar().eventsInLists()),
            code("default_view", given.calendar().defaultView()),
            code("reopen_at", given.calendar().reopenAt()),
            Fact.of("days_count", given.calendar().daysCount()),
            // A query may have words of the user.
            given("plan_query", given.calendar().planQuery(), STANDARD.calendar().planQuery()),
            flag("note_line", given.calendar().noteLine()),
            count("weekend_days", given.calendar().weekendDays()),
            flag("shade_weekends", given.calendar().shadeWeekends()),
            given("hours", given.calendar().hours(), STANDARD.calendar().hours()),
            given("week", given.calendar().week(), STANDARD.calendar().week()),
            given("month", given.calendar().month(), STANDARD.calendar().month()),
            given("list", given.calendar().list(), STANDARD.calendar().list()),
            given("year", given.calendar().year(), STANDARD.calendar().year()),
            given("entries", given.calendar().entries(), STANDARD.calendar().entries()),
            given("gestures", given.calendar().gestures(), STANDARD.calendar().gestures()),
            given("reminders", given.calendar().reminders(), STANDARD.calendar().reminders()),
            // Only how many: an address is a secret.
            count("subscriptions", given.calendar().subscriptions())),
        section(
            "safety", given.safety(), STANDARD.safety(), flag("dry_run", given.safety().dryRun())),
        section(
            "emacs",
            given.emacs(),
            STANDARD.emacs(),
            code("lock_files", given.emacs().lockFiles())),
        section(
            "ui",
            given.ui(),
            STANDARD.ui(),
            code("theme", given.ui().theme()),
            given("user_stylesheet", given.ui().userStylesheet(), STANDARD.ui().userStylesheet()),
            code("language", given.ui().language()),
            code("density", given.ui().density()),
            // A palette may be one of the user's, whose name is theirs.
            given("palette", given.ui().palette(), STANDARD.ui().palette()),
            code("layout", given.ui().layout()),
            code("strip_side", given.ui().strip().side()),
            flag("strip_on_top", given.ui().strip().onTop()),
            // What fonts the user has says something about them.
            given("fonts_interface", given.ui().fonts().text(), STANDARD.ui().fonts().text()),
            given(
                "fonts_monospace",
                given.ui().fonts().monospace(),
                STANDARD.ui().fonts().monospace()),
            given("fonts_editor", given.ui().fonts().editor(), STANDARD.ui().fonts().editor()),
            percent("fonts_editor_scale_percent", given.ui().fonts().editorScale()),
            percent("fonts_editor_line_spacing_percent", given.ui().fonts().editorLineSpacing()),
            percent("fonts_page_line_spacing_percent", given.ui().fonts().pageLineSpacing()),
            code("start_page", given.ui().startPage()),
            count("tabs", given.ui().tabs()),
            count("header_views", given.ui().headerViews()),
            count("status_items", given.ui().statusItems()),
            Fact.of("focus_width", given.ui().focusWidth()),
            Fact.of("notices_seconds", given.ui().noticesSeconds()),
            flag("sidebar_show_counts", given.ui().sidebar().showCounts()),
            Fact.of("sidebar_recent_count", given.ui().sidebar().recentCount()),
            code("sidebar_categories_order", given.ui().sidebar().categoriesOrder()),
            code("sidebar_side", given.ui().sidebar().side()),
            count("sidebar_month_marks", given.ui().sidebar().monthMarks()),
            count("inspector_sections", given.ui().inspector().sections()),
            flag("inspector_show_source", given.ui().inspector().showSource()),
            flag("outline_show_text", given.ui().outline().showText()),
            Fact.of("outline_body_lines", given.ui().outline().bodyLines()),
            flag("page_links_here", given.ui().page().linksHere()),
            code("page_sections", given.ui().page().sections()),
            count("page_facts", given.ui().page().facts()),
            flag("page_keep_line_breaks", given.ui().page().keepLineBreaks()),
            Fact.of("page_text_width", given.ui().page().textWidth()),
            count("journal_parts", given.ui().journal().parts()),
            count("journal_sections", given.ui().journal().sections()),
            code("journal_line_detail", given.ui().journal().lineDetail()),
            given(
                "journal_under_way",
                given.ui().journal().underWay(),
                STANDARD.ui().journal().underWay()),
            code(
                "journal_scheduled_before_deadline",
                given.ui().journal().scheduledBeforeDeadline()),
            count("journal_done", given.ui().journal().done()),
            count("journal_linked", given.ui().journal().linked()),
            flag("journal_on_this_day", given.ui().journal().onThisDay()),
            code("journal_stream_order", given.ui().journal().streamOrder()),
            flag("menu_in_window", given.ui().menu().inWindow()),
            code("menu_form", given.ui().menu().form()),
            flag("menu_bar_item", given.ui().menuBarItem()),
            flag("notifications", given.ui().notifications()),
            given(
                "global_capture_shortcut",
                given.ui().globalCaptureShortcut(),
                STANDARD.ui().globalCaptureShortcut())),
        section(
            "editor",
            given.editor(),
            STANDARD.editor(),
            code("keymap", given.editor().keymap()),
            code("inline_images", given.editor().inlineImages()),
            flag("wrap", given.editor().wrap()),
            flag("save_on_focus_loss", given.editor().saveOnFocusLoss()),
            Fact.of("image_width", given.editor().imageWidth()),
            flag("fold_drawers", given.editor().foldDrawers()),
            flag("fold_blocks", given.editor().foldBlocks()),
            flag("continue_lists", given.editor().continueLists()),
            flag("tab_indents_lists", given.editor().tabIndentsLists()),
            flag("return_follows_link", given.editor().returnFollowsLink()),
            flag("click_follows_link", given.editor().clickFollowsLink()),
            flag("click_checks_boxes", given.editor().clickChecksBoxes()),
            flag("paste_address_as_link", given.editor().pasteAddressAsLink()),
            code("tab_writes", given.editor().tabWrites()),
            flag("caret_blink", given.editor().caretBlink()),
            code("caret", given.editor().caret()),
            flag("highlight_code", given.editor().highlightCode()),
            flag("fade_done_headlines", given.editor().fadeDoneHeadlines()),
            flag("level_colors", given.editor().levelColors()),
            code("search_case", given.editor().searchCase()),
            flag("kills_to_clipboard", given.editor().killsToClipboard()),
            Fact.of("text_width", given.editor().textWidth()),
            flag("highlight_current_line", given.editor().highlightCurrentLine()),
            code("line_numbers", given.editor().lineNumbers()),
            flag("auto_pair", given.editor().autoPair()),
            flag("hide_leading_stars", given.editor().hideLeadingStars()),
            code("enter_on_empty_item", given.editor().enterOnEmptyItem()),
            Fact.of("autosave_seconds", given.editor().autosaveSeconds())),
        section(
            "diagnostics",
            given.diagnostics(),
            STANDARD.diagnostics(),
            count("not_keywords", given.diagnostics().notKeywords()),
            count("off", given.diagnostics().off())),
        section(
            "shortcuts",
            given.shortcuts(),
            STANDARD.shortcuts(),
            Fact.of("shortcuts", given.shortcuts().size())));
  }

  private static <T> Section section(String name, T given, T standard, Fact... facts) {
    return new Section(name, given.equals(standard), List.of(facts));
  }

  private static Fact count(String name, List<?> things) {
    return Fact.of(name, things.size());
  }

  /** A size relative to another one, as the log has whole numbers only. */
  private static Fact percent(String name, double share) {
    return Fact.of(name, Math.round(share * 100));
  }

  private static Fact flag(String name, boolean value) {
    return new Fact(name, LogValue.flag(value));
  }

  private static Fact code(String name, Enum<?> value) {
    return new Fact(name, LogValue.code(value));
  }

  /** Says whether something was chosen, and never what. */
  private static <T> Fact given(String name, T value, T standard) {
    return code(name, value.equals(standard) ? Given.DEFAULT : Given.SET);
  }
}
