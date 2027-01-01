package orgami.app.controls;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.links.WebAddress;
import orgami.app.model.EventWords;
import orgami.app.model.ReminderWords;
import orgami.app.platform.FoundIn;
import orgami.app.platform.LinkOpener;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;

/**
 * What there is to know of an event or of a reminder of the system, beside it. There is nothing to
 * change in it. Escape, Enter or a click elsewhere closes it; its address, if it has one that can
 * be opened, is the only other thing that the keyboard goes to.
 */
public final class EventPopover extends Pane {
  /** The addresses that are links here: one of mail would write to somebody. */
  private static final Set<String> WEB = Set.of("http", "https");

  private static final double GAP = 4;
  private static final double MARGIN = 8;
  private static final double WIDEST = 380;

  /** How many lines of the notes are shown. */
  private static final int NOTE_LINES = 12;

  private final StackPane overlay;
  private final VBox card = new VBox();
  private final Button close = new Button();
  private final Messages messages;

  /** What a screen reader says of the card. */
  private final StringJoiner said = new StringJoiner(", ");

  private LinkOpener opener = LinkOpener.NONE;

  /** The address of the web that can be opened; null if there is none. */
  private Hyperlink link;

  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);
  private Node before;
  private Bounds anchor;

  /**
   * @param overlay what lies over the content of the window
   */
  public EventPopover(Messages messages, StackPane overlay, SystemEvent event, LocalDate today) {
    this(messages, overlay);
    EventWords words = new EventWords(messages, today);
    said.add(words.description(event));
    add(line(words.title(event), "date-popover-title"));
    add(line(words.when(event), "event-detail"));
    event
        .place()
        .ifPresent(
            place -> add(line(messages.text("calendar.event.place", place), "event-detail")));
    // A holiday is of the preferences, and may be in calendars too.
    addCalendars(
        event.holiday() ? event.also() : event.calendars(),
        !event.also().isEmpty(),
        "calendar.event.calendar",
        EventPopover::dot);
    addNotes(event.notes());
    addAddress(event.address());
    finish(event.holiday() ? "calendar.holiday.read-only" : "calendar.event.read-only");
  }

  /**
   * @param overlay what lies over the content of the window
   */
  public EventPopover(
      Messages messages, StackPane overlay, SystemReminder reminder, LocalDate today) {
    this(messages, overlay);
    ReminderWords words = new ReminderWords(messages, today);
    said.add(words.description(reminder));
    add(line(words.title(reminder), "date-popover-title"));
    Optional.of(words.when(reminder))
        .filter(when -> !when.isEmpty())
        .ifPresent(when -> add(line(when, "event-detail")));
    addCalendars(
        reminder.calendars(),
        !reminder.also().isEmpty(),
        "calendar.reminder.list",
        found -> circle(reminder, found));
    words.priority(reminder).ifPresent(text -> addSaid(line(text, "event-detail")));
    addNotes(reminder.notes());
    addAddress(reminder.address());
    words
        .done(reminder)
        .ifPresent(text -> {
          if (reminder.doneOn().isPresent()) {
            addSaid(line(text, "event-detail"));
          } else {
            add(line(text, "event-detail"));
          }
        });
    finish("calendar.reminder.read-only");
  }

  private EventPopover(Messages messages, StackPane overlay) {
    this.messages = messages;
    this.overlay = overlay;
    getStyleClass().add("event-popover");
    card.getStyleClass().add("date-card");
  }

  /**
   * Sets what opens the address, which opens nothing before. It is given addresses of the web only.
   */
  public void setLinkOpener(LinkOpener value) {
    opener =
        LinkOpener.checked(
            value,
            () -> {
              throw new IllegalStateException("a popover opens no file");
            });
  }

  // --- What it has -------------------------------------------------------------

  private void add(Node node) {
    card.getChildren().add(node);
  }

  /** Adds what the description of the item does not say. */
  private void addSaid(Label label) {
    said.add(label.getText());
    add(label);
  }

  /**
   * Names the calendars, one line each.
   *
   * @param signs whether each has its colour, which tells one from the other
   * @param key the sentence, for a name
   */
  private void addCalendars(
      List<FoundIn> calendars, boolean signs, String key, Function<FoundIn, Node> sign) {
    for (FoundIn found : calendars) {
      found.account().ifPresent(account -> said.add(named(found.calendar(), account)));
      Label label =
          line(
              messages.text(
                  key,
                  found
                      .account()
                      .map(account -> named(found.calendar(), account))
                      .orElse(found.calendar())),
              "event-detail");
      if (signs) {
        HBox line = new HBox(sign.apply(found), label);
        line.getStyleClass().add("calendar-of-item");
        add(line);
      } else {
        add(label);
      }
    }
  }

  private String named(String calendar, String account) {
    return messages.text("calendar.found-in.account", calendar, account);
  }

  private static Node dot(FoundIn found) {
    Region dot = new Region();
    dot.getStyleClass().add("calendar-dot");
    Tint.of(found.color(), Tint.NEUTRAL).apply(dot);
    return dot;
  }

  private static Node circle(SystemReminder reminder, FoundIn found) {
    ReminderMark mark = new ReminderMark();
    mark.show(reminder.withColor(found.color()));
    return mark;
  }

  private void addNotes(Optional<String> notes) {
    notes
        .map(String::strip)
        .filter(text -> !text.isEmpty())
        .ifPresent(text -> {
          List<String> lines = text.lines().limit(NOTE_LINES + 1L).toList();
          addSaid(
              new Notes(
                  lines.size() > NOTE_LINES
                      ? String.join("\n", lines.subList(0, NOTE_LINES)) + "\n…"
                      : String.join("\n", lines)));
        });
  }

  /** An address that could run something, or that leads elsewhere than it says, is only a text. */
  private void addAddress(Optional<String> address) {
    if (address.isEmpty()) {
      return;
    }
    Optional<URI> web = web(address.get());
    if (web.isEmpty()) {
      addSaid(line(address.get(), "event-detail"));
      return;
    }
    URI found = web.get();
    link = new Hyperlink(found.toString());
    link.setWrapText(true);
    link.setMaxWidth(WIDEST);
    link.setMinHeight(USE_PREF_SIZE);
    link.setOnAction(_ -> {
      link.setVisited(false);
      opener.open(found);
    });
    said.add(found.toString());
    add(link);
  }

  private static Optional<URI> web(String address) {
    String text = address.strip();
    int colon = text.indexOf(':');
    return colon > 0 && WEB.contains(text.substring(0, colon).toLowerCase(Locale.ROOT))
        ? WebAddress.of(text.substring(0, colon), text.substring(colon + 1))
        : Optional.empty();
  }

  /** As many lines as are shown, however long each is, then one that says that there are more. */
  private static final class Notes extends Label {
    Notes(String text) {
      super(text);
      getStyleClass().addAll("event-detail", "event-notes");
      setWrapText(true);
      setMaxWidth(WIDEST);
      setAlignment(Pos.TOP_LEFT);
      // In a low window they give way, and not the button.
      VBox.setVgrow(this, Priority.ALWAYS);
    }

    @Override
    protected double computePrefHeight(double width) {
      // Without an end to its lines it is as high as they are many.
      long lines = Math.max(1, getText().lines().count());
      double most = Math.ceil(super.computePrefHeight(100_000) / lines * (NOTE_LINES + 1));
      return Math.min(super.computePrefHeight(width), most);
    }

    @Override
    protected double computeMaxHeight(double width) {
      return prefHeight(width);
    }
  }

  private void finish(String about) {
    add(line(messages.text(about), "date-popover-about"));
    close.setText(messages.text("calendar.event.close"));
    close.setOnAction(_ -> close());
    card.getChildren().add(close);
    card.setAccessibleRole(AccessibleRole.PARENT);
    card.setAccessibleText(said.toString());
    // The keyboard is on the button: what is said there is all that the card has.
    close.setAccessibleHelp(said.toString());
    getChildren().add(card);
    card.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        press -> {
          // The second half of a double click on the event is not meant for this.
          if (press.getClickCount() == 1) {
            close();
          }
          press.consume();
        });
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        key -> {
          boolean onLink = link != null && link.isFocused();
          switch (key.getCode()) {
            case ESCAPE -> close();
            case ENTER -> {
              if (onLink) {
                link.fire();
              } else {
                close();
              }
            }
            case SPACE -> {
              if (onLink) {
                link.fire();
              }
            }
            case TAB -> {
              if (link != null) {
                // As the Tab key does, so that it is seen where the keyboard is.
                if (onLink) {
                  link.requestFocusTraversal(TraversalDirection.NEXT);
                } else {
                  close.requestFocusTraversal(TraversalDirection.PREVIOUS);
                }
              }
            }
            default -> {}
          }
          // There is nowhere else to go, and no command applies to what is shown.
          if (!key.isShortcutDown()) {
            key.consume();
          }
        });
  }

  private static Label line(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMaxWidth(WIDEST);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** Opens it beside a node, which gets the focus back. */
  public void show(Node beside) {
    anchor = overlay.sceneToLocal(beside.localToScene(beside.getLayoutBounds()));
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    close.requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Closes it and gives the focus back. */
  public void close() {
    if (!isOpen()) {
      return;
    }
    Node back = before;
    remove();
    if (back != null && back.getScene() == overlay.getScene()) {
      back.requestFocus();
    } else {
      overlay.getScene().getRoot().requestFocus();
    }
  }

  private void remove() {
    overlay.getScene().focusOwnerProperty().removeListener(focus);
    overlay.getChildren().remove(this);
    before = null;
  }

  private void focusMoved(Node owner) {
    // Nothing has the focus for a moment when a node goes.
    if (owner != null && owner != close && owner != link && isOpen()) {
      remove();
    }
  }

  @Override
  protected void layoutChildren() {
    double width = Math.min(Math.min(card.prefWidth(-1), WIDEST), getWidth() - 2 * MARGIN);
    double height = Math.min(card.prefHeight(width), getHeight() - 2 * MARGIN);
    double x = anchor.getMinX();
    double y = anchor.getMaxY() + GAP;
    if (y + height > getHeight() - MARGIN) {
      y = anchor.getMinY() - GAP - height;
    }
    card.resizeRelocate(
        Math.round(Math.clamp(x, MARGIN, Math.max(MARGIN, getWidth() - MARGIN - width))),
        Math.round(Math.clamp(y, MARGIN, Math.max(MARGIN, getHeight() - MARGIN - height))),
        width,
        height);
  }
}
