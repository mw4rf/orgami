package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.CalendarLines.Account;
import orgami.app.model.CalendarLines.Id;
import orgami.app.model.CalendarLines.Line;

/**
 * The calendars of one source, each with a box that shows or hides it, under the names of their
 * accounts if there are several. It decides nothing: a click is told, and the boxes change when
 * they are {@link #show shown} again, where the keyboard stays.
 *
 * <p>Keys: Tab and the arrows go from box to box, and the space bar changes one.
 */
public final class CalendarBoxes extends VBox {
  private static final PseudoClass FIXED = PseudoClass.getPseudoClass("fixed");

  private final Messages messages;
  private final Consumer<Id> onClick;
  private final List<Box> boxes = new ArrayList<>();
  private List<Account> shown = List.of();

  /**
   * @param onClick is asked to show a calendar that is hidden, and to hide one that is shown; not
   *     for one that the preferences cannot name
   */
  public CalendarBoxes(Messages messages, Consumer<Id> onClick) {
    this.messages = messages;
    this.onClick = onClick;
    getStyleClass().add("calendar-boxes");
  }

  /** Shows the calendars of a source as they are now. */
  public void show(List<Account> accounts) {
    if (!places(accounts).equals(places(shown))) {
      make(accounts);
    }
    shown = List.copyOf(accounts);
    List<Line> lines = accounts.stream().flatMap(account -> account.lines().stream()).toList();
    for (int i = 0; i < boxes.size(); i++) {
      boxes.get(i).show(lines.get(i));
    }
  }

  /** What makes other nodes necessary; a box that is checked or not stays the same one. */
  private static List<Object> places(List<Account> accounts) {
    List<Object> places = new ArrayList<>();
    for (Account account : accounts) {
      places.add(account.title());
      account.lines().forEach(line -> places.add(line.id()));
    }
    return places;
  }

  private void make(List<Account> accounts) {
    Optional<Id> focused =
        boxes.stream().filter(Node::isFocused).map(box -> box.line.id()).findFirst();
    boxes.clear();
    List<Node> nodes = new ArrayList<>();
    for (Account account : accounts) {
      account
          .title()
          .ifPresent(title -> {
            Label name = new Label(title);
            name.getStyleClass().add("calendar-account");
            nodes.add(name);
          });
      for (Line line : account.lines()) {
        Box box = new Box(line);
        boxes.add(box);
        nodes.add(box);
      }
    }
    getChildren().setAll(nodes);
    boxes.stream()
        .filter(box -> focused.filter(box.line.id()::equals).isPresent())
        .findFirst()
        .ifPresent(Node::requestFocus);
  }

  /** The line of a calendar. */
  private final class Box extends HBox {
    private final CalendarMark mark = new CalendarMark();
    private final Label name = new Label();
    private final Label unread = new Label();
    private final Tooltip tooltip = new Tooltip();
    private Line line;

    Box(Line line) {
      this.line = line;
      getStyleClass().add("calendar-line");
      name.setMinWidth(0);
      name.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(name, Priority.ALWAYS);
      unread.getStyleClass().add("calendar-word");
      unread.setMinWidth(Region.USE_PREF_SIZE);
      getChildren().addAll(mark, name, unread);
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.CHECK_BOX);
      addEventHandler(
          MouseEvent.MOUSE_CLICKED,
          event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) {
              requestFocus();
              click();
              event.consume();
            }
          });
      addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    }

    private void keyPressed(KeyEvent event) {
      if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
        return;
      }
      if (event.getCode() == KeyCode.SPACE) {
        click();
      } else if (event.getCode() == KeyCode.DOWN && boxes.getLast() != this) {
        // As the Tab key does, so that it is seen where the keyboard is.
        requestFocusTraversal(TraversalDirection.NEXT);
      } else if (event.getCode() == KeyCode.UP && boxes.getFirst() != this) {
        requestFocusTraversal(TraversalDirection.PREVIOUS);
      } else {
        return;
      }
      event.consume();
    }

    private void click() {
      if (line.named()) {
        onClick.accept(line.id());
      }
    }

    void show(Line now) {
      line = now;
      mark.show(now.calendar().color(), now.shown());
      name.setText(now.label(messages));
      unread.setText(now.unread().orElse(""));
      unread.setManaged(now.unread().isPresent());
      pseudoClassStateChanged(FIXED, !now.named());
      String why = now.named() ? "" : messages.text("calendars.cannot-name");
      setAccessibleText(now.spoken(messages));
      setAccessibleHelp(why);
      // A long name may be cut; the keyboard gets here even if the box cannot be changed.
      tooltip.setText(why.isEmpty() ? now.label(messages) : why);
      Tooltip.install(this, tooltip);
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return attribute == AccessibleAttribute.SELECTED
          ? (Object) line.shown()
          : super.queryAccessibleAttribute(attribute, parameters);
    }
  }
}
