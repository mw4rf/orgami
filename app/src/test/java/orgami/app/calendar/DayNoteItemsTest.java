package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;

import java.nio.file.Path;
import java.time.Year;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Control;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.DayNoteAgenda;
import orgami.engine.notes.DayNotes;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.text.SourceText;

/** The tasks of the note of a day, in all the views of the calendar. */
@ExtendWith(HeadlessFx.class)
class DayNoteItemsTest extends ShownView<Control> {
  private static final Path ROOT = Path.of("org").toAbsolutePath();
  private static final Preferences PREFERENCES = Preferences.DEFAULTS;

  /** One has a date on the same day, another is due, and two tasks have none. */
  private static final String TEXT =
      """
      * TODO Walk <2026-03-02 Mon 09:00-10:30>
      * TODO Paint
      * TODO Tax
      DEADLINE: <2026-03-02 Mon>
      * NEXT Letter
      * TODO Call :tag:
      * DONE Old
      """;

  private record Views(
      MonthGridModel month, TimeGridModel week, YearModel year, TimelineModel timeline) {}

  private static Views views(Language language) {
    FileOutline file =
        FileOutline.of(
            new SettingsReader(PREFERENCES)
                .read(ROOT.resolve("journal").resolve(MONDAY + ".org"), SourceText.of(TEXT)));
    List<FileOutline> files = List.of(file);
    AgendaSource agenda =
        DayNoteAgenda.of(
            WorkspaceAgenda.of(files, PREFERENCES.agenda()),
            DayNotes.of(PREFERENCES.notes(), List.of(ROOT)),
            true,
            files);
    Messages messages = Messages.load(language);
    EntryColors colors = EntryColors.byCategory();
    return CompletableFuture.supplyAsync(() ->
            new Views(
                new MonthGridRequest(
                        YearMonth.from(MONDAY), Filter.NONE, PREFERENCES, files, agenda, MONDAY)
                    .evaluate(messages, colors),
                new TimeGridRequest(MONDAY, 7, Filter.NONE, PREFERENCES, files, agenda, MONDAY)
                    .evaluate(messages, colors),
                new YearRequest(Year.from(MONDAY), Filter.NONE, PREFERENCES, files, agenda, MONDAY)
                    .evaluate(),
                new TimelineRequest(
                        new TimelinePeriod(MONDAY, MONDAY.plusDays(6)),
                        Filter.NONE,
                        PREFERENCES,
                        files,
                        agenda,
                        MONDAY)
                    .evaluate(messages, colors)))
        .join();
  }

  private static List<String> names(Stream<GridItem> items) {
    return items.map(item -> item.row().plainTitle() + (item.isOfNote() ? " (note)" : "")).toList();
  }

  /** With a date on the day they are there once, and that is the date. */
  @Test
  void theyAreAllDayOnTheDayOfTheNote() {
    Views views = views(Language.ENGLISH);
    GridDay day = views.week().days().getFirst();
    assertEquals(List.of("Paint (note)", "Call (note)"), names(day.allDay().stream()));
    assertEquals(1, day.timed().size());
    assertEquals(List.of("Tax"), names(day.deadlines().stream()));
    assertTrue(views.week().days().stream().skip(1).flatMap(GridDay::items).findAny().isEmpty());

    List<String> all = names(views.timeline().days().getFirst().items().stream());
    assertEquals(4, all.size());
    assertTrue(all.containsAll(List.of("Tax", "Paint (note)", "Call (note)")), all::toString);
    assertEquals(
        all,
        views.month().days().stream()
            .filter(one -> one.date().equals(MONDAY))
            .flatMap(one -> names(one.items().stream()).stream())
            .toList());
    assertEquals(4, views.year().count(MONDAY));
  }

  @Test
  void aScreenReaderSaysThatTheyAreInTheNote() {
    List<String> said =
        views(Language.ENGLISH).month().days().stream()
            .flatMap(day -> day.items().stream())
            .map(GridItem::description)
            .toList();
    assertTrue(
        said.stream()
            .anyMatch(text ->
                text.startsWith("TODO, Call, in the note of the day, Monday 2 March 2026, tag")),
        said::toString);
  }

  /** There is no date that a gesture could move. */
  @Test
  void theyAreNotMoved() {
    views(Language.ENGLISH)
        .week()
        .days()
        .getFirst()
        .allDay()
        .forEach(item ->
            assertEquals(
                Optional.of(MovableDate.Obstacle.OF_NOTE), new MovableDate(item).obstacle()));
  }

  private Control make(String name, Views views, Language language) {
    Messages messages = Messages.load(language);
    return switch (name) {
      case "timeline" -> {
        TimelineView view = new TimelineView(messages);
        view.show(views.timeline());
        yield view;
      }
      case "month" -> {
        MonthGridView view = new MonthGridView(messages);
        view.show(views.month());
        yield view;
      }
      default -> {
        TimeGridView view = new TimeGridView(messages, () -> MONDAY.atTime(9, 0));
        view.show(views.week());
        yield view;
      }
    };
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void theirChipsHaveTheirSign(Language language) {
    Views views = views(language);
    for (String name : List.of("timeline", "month", "week")) {
      show(() -> make(name, views, language), 1000, 800);
      List<EntryChip> chips = visible(EntryChip.class);
      assertEquals(4, chips.size(), name);
      for (EntryChip chip : chips) {
        boolean ofNote = chip.item().isOfNote();
        assertEquals(ofNote, isSeen(chip, ".chip-note"), name);
        assertFalse(ofNote && isSeen(chip, ".chip-bar"), name);
      }
      Snapshots.save(
          "day-note-items-" + name + "-" + language.name().toLowerCase(Locale.ROOT), scene);
    }
  }

  private static boolean isSeen(EntryChip chip, String part) {
    return HeadlessFx.call(
        () -> Optional.ofNullable(chip.lookup(part)).filter(Node::isVisible).isPresent());
  }
}
