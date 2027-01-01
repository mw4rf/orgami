package orgami.app.views.preferences;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.CalendarBoxes;
import orgami.app.i18n.Messages;
import orgami.app.model.CalendarLines;
import orgami.app.model.CalendarLines.Group;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemCalendar.State;
import orgami.engine.preferences.PreferencePath;

/**
 * The calendar of the system, or its reminders: the switch, how the source stands in words, the
 * button that has the system ask, and its calendars with their boxes. Nothing is asked of the
 * system before the user says so: turning the switch on is that, and the source does it.
 */
final class SystemSourceSection implements Section {
  /**
   * The part of a page.
   *
   * @param words the beginning of the keys of what is said of its states
   * @param key the switch
   * @param more other settings of it, below its calendars
   * @param isUseful whether these have a use now; else they are folded
   */
  record Kind(
      Group group, String words, Field key, List<Field> more, Predicate<PreferenceStore> isUseful)
      implements Part {
    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return new SystemSourceSection(context, this);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return Stream.concat(Stream.of(key), more.stream())
          .map(field -> Entry.of(field.id(), field.on(host)));
    }
  }

  private static final PreferencePath DRY_RUN = PreferencePath.of("safety", "dry_run");

  private final Context context;
  private final Messages messages;
  private final Kind kind;
  private final PreferencePath key;
  private final Form toggle;
  private final Label state = new Label();
  private final Button ask = new Button();
  private final CalendarBoxes boxes;
  private final VBox standing;
  private final Form more;
  private final VBox box;
  private final ChangeListener<CalendarLines> listener = (_, _, _) -> showState();
  private boolean changedOnly;

  private SystemSourceSection(Context context, Kind kind) {
    this.context = context;
    this.messages = context.messages();
    this.kind = kind;
    this.key = Part.below(Part.TOP, kind.key().id());
    toggle = new Form(context, List.of(place(kind.key())));
    more =
        new Form(
            context,
            kind.more().stream().map(this::place).toList(),
            Form.Manner.usual(context).folding(_ -> !kind.isUseful().test(context.store())));
    state.getStyleClass().add("preference-text");
    state.setWrapText(true);
    ask.setMinWidth(Region.USE_PREF_SIZE);
    ask.setOnAction(_ -> context.calendars().ask().accept(kind.group()));
    boxes = boxes(context);
    standing = new VBox(state, ask, boxes);
    standing.getStyleClass().add("preference-standing");
    box = new VBox(toggle.node(), standing, more.node());
    box.getStyleClass().add("preference-source");
    context.calendars().lines().addListener(listener);
    showState();
  }

  private Form.Place place(Field field) {
    return new Form.Place(field.on(context.host()), Part.below(Part.TOP, field.id()));
  }

  /**
   * Makes the boxes of the panel Calendars. A click waits for what is on its way to the file, as
   * the panel writes it too.
   */
  static CalendarBoxes boxes(Context context) {
    return new CalendarBoxes(
        context.messages(),
        id -> context.store().whenIdle(() -> context.calendars().toggle().accept(id)));
  }

  @Override
  public Node node() {
    return box;
  }

  @Override
  public Stream<Section> all() {
    return Stream.of(this, toggle, more);
  }

  @Override
  public void refresh() {
    toggle.refresh();
    more.refresh();
    showState();
  }

  @Override
  public boolean filter(boolean changedOnly) {
    this.changedOnly = changedOnly;
    boolean any = toggle.filter(changedOnly) | more.filter(changedOnly);
    showState();
    return any;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    return toggle.spot(setting).or(() -> more.spot(setting));
  }

  @Override
  public void close() {
    toggle.close();
    more.close();
    context.calendars().lines().removeListener(listener);
  }

  /** What is said of the source. */
  String state() {
    return state.getText();
  }

  /** The button that has the system ask; out of sight where it would do nothing. */
  Button askButton() {
    return ask;
  }

  private void showState() {
    Optional<CalendarLines.Source> source =
        context.calendars().lines().getValue().source(kind.group());
    boolean there =
        context.system() == OperatingSystem.MACOS
            && source.filter(one -> one.reading().state() == State.NOT_AVAILABLE).isEmpty();
    boolean wanted = context.store().value(key).filter(Boolean.TRUE::equals).isPresent();
    toggle.setAvailable(key, there);
    state.setText(
        !there
            ? own("not-available")
            : !wanted ? "" : source.map(this::said).orElseGet(this::notRead));
    Optional<String> button =
        there && wanted ? source.flatMap(one -> one.ask(messages)) : Optional.empty();
    if (button.isEmpty() && ask.isFocused()) {
      toggle.focus();
    }
    button.ifPresent(ask::setText);
    List<CalendarLines.Account> accounts =
        wanted ? source.map(CalendarLines.Source::accounts).orElse(List.of()) : List.of();
    boxes.show(accounts);
    Section.show(state, !state.getText().isEmpty());
    Section.show(ask, button.isPresent());
    Section.show(boxes, !accounts.isEmpty());
    Section.show(standing, !changedOnly && state.isVisible());
  }

  private String said(CalendarLines.Source source) {
    return switch (source.reading().state()) {
      case OFF -> messages.text("preferences.calendars.waiting");
      case ALLOWED -> messages.text(kind.words() + ".allowed");
      case REFUSED -> titled("refused");
      case FAILED -> titled("failed");
      case NOT_ASKED -> own("not-asked");
      case ENDED_THE_APPLICATION -> own("ended");
      case NOT_AVAILABLE -> own("not-available");
    };
  }

  /** It is on in the file and is not read: a dry run keeps it from that, or it begins. */
  private String notRead() {
    boolean dry = context.store().value(DRY_RUN).filter(Boolean.TRUE::equals).isPresent();
    return messages.text(dry ? "preferences.calendars.dry-run" : "preferences.calendars.waiting");
  }

  /** As the notice of the main window has it. */
  private String titled(String state) {
    return messages.text(kind.words() + "." + state + ".title")
        + ". "
        + messages.text(kind.words() + "." + state + ".text");
  }

  /** Where the notice speaks of its own button, this page speaks of the one below. */
  private String own(String state) {
    return messages.text(
        "preferences.calendars." + kind.group().name().toLowerCase(Locale.ROOT) + "." + state);
  }
}
