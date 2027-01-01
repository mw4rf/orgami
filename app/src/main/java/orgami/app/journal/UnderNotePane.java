package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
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
 * lists of the same day stay meanwhile. A click on the head of a list folds it, on every day. Used
 * on the JavaFX Application Thread.
 */
public final class UnderNotePane extends VBox {
  private static final Log LOG = Log.of(UnderNotePane.class);

  /** How many lines of a kind there are before the user asks for all. */
  private static final int FIRST = 10;

  /** The lists, by the words that are kept of those that are folded. */
  private enum Part {
    LINKED("linked"),
    ON_THIS_DAY("on-this-day");

    private final String word;

    Part(String word) {
      this.word = word;
    }
  }

  /** A list in sight. */
  private record Shown(Part part, FoldHead head, VBox lines) {
    void show(boolean open) {
      head.show(open);
      lines.setVisible(open);
      lines.setManaged(open);
    }
  }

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

  private List<Shown> parts = List.of();
  private final ReadOnlyObjectWrapper<Set<String>> folded =
      new ReadOnlyObjectWrapper<>(this, "folded", Set.of());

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

  // --- Folds -----------------------------------------------------------------

  /** The lists that are folded, by their words: to be kept. */
  public ReadOnlyObjectProperty<Set<String>> foldedProperty() {
    return folded.getReadOnlyProperty();
  }

  /** Folds the lists that {@link #foldedProperty} had, and no others; unknown words are nothing. */
  public void setFolded(Set<String> kept) {
    folded.set(
        Stream.of(Part.values())
            .map(part -> part.word)
            .filter(kept::contains)
            .collect(Collectors.toUnmodifiableSet()));
    parts.forEach(part -> part.show(isOpen(part.part())));
  }

  private boolean isOpen(Part part) {
    return !folded.get().contains(part.word);
  }

  private void fold(Part part, boolean open) {
    Set<String> all = new HashSet<>(folded.get());
    if (open ? all.remove(part.word) : all.add(part.word)) {
      setFolded(all);
    }
  }

  // --- What is in sight ------------------------------------------------------

  private void show(UnderNote value) {
    shown = value;
    int focused =
        buttons().stream().filter(Node::isFocused).findFirst().map(buttons()::indexOf).orElse(-1);
    List<Shown> all = new ArrayList<>();
    if (!value.groups().isEmpty()) {
      all.add(linked(value));
    }
    if (!value.years().isEmpty()) {
      int size = value.years().size();
      Shown years =
          part(
              Part.ON_THIS_DAY,
              messages.text("journal.under.past"),
              messages.whole(size),
              messages.count("journal.part.lines", size));
      DateWords dates = new DateWords(messages, today);
      value.years().forEach(year -> years.lines().getChildren().add(row(year, dates)));
      all.add(years);
    }
    parts = List.copyOf(all);
    getChildren()
        .setAll(
            all.stream()
                .map(part -> {
                  VBox node = new VBox(part.head(), part.lines());
                  node.getStyleClass().add("under-note-part");
                  return node;
                })
                .toList());
    setVisible(!all.isEmpty());
    setManaged(!all.isEmpty());
    // A line that is gone leaves the keyboard to the next one.
    if (focused >= 0) {
      focus(focused);
    }
  }

  private void focus(int index) {
    List<ButtonBase> all = buttons();
    if (!all.isEmpty()) {
      all.get(Math.min(index, all.size() - 1)).requestFocus();
    }
  }

  private Shown linked(UnderNote value) {
    boolean cut = value.groups().stream().anyMatch(Group::cut);
    String count = messages.whole(value.linked());
    String all = cut ? messages.text("journal.under.or-more", count) : count;
    Shown shownPart =
        part(
            Part.LINKED,
            messages.text("journal.under.linked"),
            all,
            cut ? all : messages.count("journal.part.lines", value.linked()));
    VBox part = shownPart.lines();
    for (Group group : value.groups()) {
      if (value.groups().size() > 1) {
        part.getChildren().add(label(name(group.kind()), "under-note-kind"));
      }
      List<Line> lines = group.lines();
      boolean isWhole = whole.contains(group.kind()) || lines.size() <= FIRST;
      lines.stream()
          .limit(isWhole ? lines.size() : FIRST)
          .map(this::row)
          .forEach(part.getChildren()::add);
      int others = group.total() - lines.size();
      if (!isWhole) {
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
    return shownPart;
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
          int at = buttons().indexOf(button);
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
          case CHANGES -> throw new IllegalStateException("not a line of these lists");
        };
    String said =
        messages.text(
            switch (line.kind()) {
              case LINKS -> "journal.under.link.of";
              case DATES -> "journal.under.date.of";
              case MENTIONS -> "journal.under.mention.of";
              case CHANGES -> throw new IllegalStateException("not a line of these lists");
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

  /**
   * @param size how many lines there are, in words
   */
  private Shown part(Part part, String title, String count, String size) {
    HBox names = new HBox(label(title, "page-links-title"), label(count, "under-note-count"));
    names.getStyleClass().add("under-note-head");
    VBox lines = new VBox();
    lines.getStyleClass().add("under-note-list");
    FoldHead head = new FoldHead(messages, title, size, names, open -> fold(part, open));
    Shown made = new Shown(part, head, lines);
    made.show(isOpen(part));
    return made;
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

  /**
   * The lines and the buttons that show all of them, from the top; none of a list that is folded.
   */
  public List<ButtonBase> stops() {
    return parts.stream().flatMap(UnderNotePane::stops).toList();
  }

  /** The heads of the lists that are there, from the top. */
  public List<ButtonBase> heads() {
    return parts.stream().map(part -> (ButtonBase) part.head()).toList();
  }

  /** The heads and what is under them, from the top. */
  private List<ButtonBase> buttons() {
    return parts.stream()
        .flatMap(part -> Stream.concat(Stream.of(part.head()), stops(part)))
        .toList();
  }

  private static Stream<ButtonBase> stops(Shown part) {
    return part.lines().getChildren().stream()
        .filter(line -> line instanceof ButtonBase && part.lines().isVisible())
        .map(ButtonBase.class::cast);
  }

  /** Whether the lists are those of the state that was shown last. */
  public boolean isReady() {
    return asked == null || known != null && !busy;
  }

  boolean hasFailed() {
    return failed;
  }
}
