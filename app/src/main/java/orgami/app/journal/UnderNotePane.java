package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.journal.UnderNote.Group;
import orgami.app.journal.UnderNote.Line;
import orgami.app.journal.UnderNote.Target;
import orgami.app.journal.UnderNote.Words;
import orgami.app.journal.UnderNote.Year;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.links.Backlinks;
import orgami.engine.preferences.JournalPreferences.Linked;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The two lists under the note of a day (plan/UI.md §3, "Under the note"): what is linked to this
 * day, and the same day of earlier years. It is invisible as long as both are empty.
 *
 * <p>What it lists is found in the background, once the links of the state are known; the former
 * lists of the same day stay meanwhile. Used on the JavaFX Application Thread.
 */
public final class UnderNotePane extends VBox {
  private static final Log LOG = Log.of(UnderNotePane.class);

  /** How many lines of a kind there are before the user asks for all. */
  private static final int FIRST = 10;

  /** What the lists are made of; they are the same as long as this is. */
  private record Asked(LocalDate day, WorkspaceContent content, Preferences of, LocalDate today) {
    @Override
    public String toString() {
      return "Asked[" + day + "]";
    }
  }

  private final Messages messages;
  private final Function<WorkspaceContent, Optional<Backlinks>> backlinks;
  private final Consumer<Target> open;
  private final Background.Slot slot;
  private Asked asked;
  private SessionState state;

  /** Those that the lists were asked with; null as long as they are not known. */
  private Backlinks known;

  /** Grows with each question, so that one whose answer is not wanted any more ends early. */
  private volatile long questions;

  private UnderNote shown = UnderNote.NONE;
  private LocalDate today = LocalDate.EPOCH;

  /** The kinds of which the user has asked for all lines, on this day. */
  private final Set<Linked> whole = EnumSet.noneOf(Linked.class);

  private boolean busy;
  private boolean failed;

  /**
   * @param backlinks gives what links to what in a state of the files, once it is known; {@link
   *     #showLinks} is to be called then
   * @param open goes where a line leads
   */
  UnderNotePane(
      Background background,
      Messages messages,
      Function<WorkspaceContent, Optional<Backlinks>> backlinks,
      Consumer<Target> open) {
    this.messages = messages;
    this.backlinks = backlinks;
    this.open = open;
    this.slot = background.slot();
    getStyleClass().add("under-note");
    show(UnderNote.NONE);
  }

  /** Shows the lists of a day in a state of the session. */
  void show(LocalDate day, SessionState now) {
    Asked wanted = new Asked(day, now.content(), now.preferences(), now.today());
    if (wanted.equals(asked)) {
      return;
    }
    if (asked == null || !asked.day().equals(day)) {
      hide();
    }
    asked = wanted;
    state = now;
    known = null;
    find();
  }

  /** Lists nothing, and forgets the day. */
  void hide() {
    questions++;
    slot.cancel();
    asked = null;
    state = null;
    known = null;
    busy = false;
    whole.clear();
    if (!shown.isEmpty()) {
      show(UnderNote.NONE);
    }
  }

  /** Follows the links, once those of a state are found. */
  void showLinks() {
    if (asked != null) {
      find();
    }
  }

  private void find() {
    Optional<Backlinks> links = backlinks.apply(asked.content());
    if (links.isEmpty() || links.get() == known) {
      return;
    }
    known = links.get();
    LocalDate day = asked.day();
    SessionState now = state;
    long question = ++questions;
    busy = true;
    slot.submit(
        () -> UnderNote.of(day, now, links.get(), messages, () -> question != questions),
        found -> {
          busy = false;
          failed = false;
          today = now.today();
          if (!found.equals(shown)) {
            show(found);
          }
        },
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("What is under a note could not be found: {0}", LogValue.type(failure));
          show(UnderNote.NONE);
        });
  }

  // --- What is in sight ------------------------------------------------------

  private void show(UnderNote value) {
    shown = value;
    int focused =
        stops().stream().filter(Node::isFocused).findFirst().map(stops()::indexOf).orElse(-1);
    List<Node> all = new ArrayList<>();
    if (!value.groups().isEmpty()) {
      all.add(linked(value));
    }
    if (!value.years().isEmpty()) {
      VBox years = part(messages.text("journal.under.past"), "");
      DateWords dates = new DateWords(messages, today);
      value.years().forEach(year -> years.getChildren().add(row(year, dates)));
      all.add(years);
    }
    getChildren().setAll(all);
    setVisible(!all.isEmpty());
    setManaged(!all.isEmpty());
    // A line that is gone leaves the keyboard to the next one.
    if (focused >= 0) {
      focus(focused);
    }
  }

  private void focus(int index) {
    List<ButtonBase> all = stops();
    if (!all.isEmpty()) {
      all.get(Math.min(index, all.size() - 1)).requestFocus();
    }
  }

  private Node linked(UnderNote value) {
    boolean cut = value.groups().stream().anyMatch(Group::cut);
    String count = messages.whole(value.linked());
    VBox part =
        part(
            messages.text("journal.under.linked"),
            cut ? messages.text("journal.under.or-more", count) : count);
    for (Group group : value.groups()) {
      if (value.groups().size() > 1) {
        part.getChildren().add(label(name(group.kind()), "under-note-kind"));
      }
      List<Line> lines = group.lines();
      boolean all = whole.contains(group.kind()) || lines.size() <= FIRST;
      lines.stream()
          .limit(all ? lines.size() : FIRST)
          .map(this::row)
          .forEach(part.getChildren()::add);
      int others = group.total() - lines.size();
      if (!all) {
        part.getChildren().add(showAll(group));
      } else if (others > 0) {
        part.getChildren()
            .add(
                label(
                    group.cut()
                        ? messages.text("mentions.more.cut", messages.whole(others))
                        : messages.count("backlinks.more", others),
                    "page-links-more"));
      }
    }
    return part;
  }

  private Button showAll(Group group) {
    String count = messages.whole(group.lines().size());
    Button button = new Button(messages.text("journal.under.all", count));
    button.getStyleClass().addAll("quiet-button", "under-note-all");
    button.setMinWidth(USE_PREF_SIZE);
    button.setAccessibleText(messages.text("journal.under.all.of", name(group.kind()), count));
    onPressed(
        button,
        () -> {
          // The first of the lines that appear stands where the button was.
          int at = stops().indexOf(button);
          whole.add(group.kind());
          show(shown);
          focus(at);
        });
    return button;
  }

  private String name(Linked kind) {
    return messages.text("journal.under." + kind.word());
  }

  private Button row(Line line) {
    Icon icon =
        switch (line.kind()) {
          case LINKS -> Icon.PAGE;
          case DATES -> Icon.SCHEDULED;
          case MENTIONS -> Icon.QUOTE;
        };
    String said =
        messages.text(
            switch (line.kind()) {
              case LINKS -> "journal.under.link.of";
              case DATES -> "journal.under.date.of";
              case MENTIONS -> "journal.under.mention.of";
            },
            joined(line.name(), line.place(), line.words().whole().strip()));
    return row(icon, line.name(), line.place(), line.words(), said, line.target());
  }

  private Button row(Year year, DateWords dates) {
    String ago =
        year.ago().isPresent() ? messages.count("journal.under.ago", year.ago().getAsInt()) : "";
    String words = year.words().isEmpty() ? messages.text("notes.day.empty.short") : year.words();
    return row(
        Icon.NOTE,
        String.format(Locale.ROOT, "%d", year.day().getYear()),
        ago,
        new Words(words, "", ""),
        joined(messages.text("notes.day.of", dates.dayMonthAndYear(year.day())), ago, words),
        new Target.ToDay(year.day(), OptionalInt.empty()));
  }

  private static String joined(String... parts) {
    return String.join(", ", Stream.of(parts).filter(part -> !part.isEmpty()).toList());
  }

  private Button row(
      Icon icon, String name, String detail, Words words, String said, Target target) {
    VBox lines =
        new VBox(
            new KeptLine(
                Optional.empty(),
                label(name, "under-note-name"),
                Optional.of(label(detail, "under-note-place"))));
    lines.getStyleClass().add("under-note-lines");
    if (words.named().isEmpty() && !words.isEmpty()) {
      lines.getChildren().add(label(words.before(), "under-note-text"));
    } else if (!words.isEmpty()) {
      lines
          .getChildren()
          .add(
              new KeptLine(
                  Optional.of(label(words.before(), "under-note-text")),
                  label(words.named(), "under-note-named"),
                  Optional.of(label(words.after(), "under-note-text"))));
    }
    Button button = new RowButton(icon.node(), lines);
    button.setAccessibleText(said);
    onPressed(button, () -> open.accept(target));
    return button;
  }

  private static void onPressed(Button button, Runnable action) {
    button.setOnAction(_ -> action.run());
    button.setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER) {
        event.consume();
        action.run();
      }
    });
  }

  private static VBox part(String title, String count) {
    HBox head = new HBox(label(title, "page-links-title"));
    head.getStyleClass().add("under-note-head");
    if (!count.isEmpty()) {
      head.getChildren().add(label(count, "under-note-count"));
    }
    VBox part = new VBox(head);
    part.getStyleClass().add("under-note-part");
    return part;
  }

  private static Label label(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    label.setMinWidth(0);
    return label;
  }

  // --- What is there ---------------------------------------------------------

  /** What is listed. */
  UnderNote shown() {
    return shown;
  }

  /** The lines and the buttons that show all of them, from the top. */
  public List<ButtonBase> stops() {
    return getChildren().stream()
        .flatMap(part -> ((VBox) part).getChildren().stream())
        .filter(ButtonBase.class::isInstance)
        .map(ButtonBase.class::cast)
        .toList();
  }

  /** Whether the lists are those of the state that was shown last. */
  public boolean isReady() {
    return asked == null || known != null && !busy;
  }

  boolean hasFailed() {
    return failed;
  }
}
