package orgami.app.journal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.WordFlow;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.journal.PageRow.Heading;
import orgami.app.model.DateMark;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * What is under the line of the day that is open: the first lines of its text, its dates in words,
 * its boxes, and what can be done with it (plan/UI.md §3, Journal). There is one for the page, as
 * at most one line is open. It stays the same while the lines are made again, and so does what has
 * the keyboard in it.
 *
 * <p>Tab and Shift-Tab, or Right and Left, go from one control to the next; Tab leaves the last one
 * for the next line, and Shift-Tab and Left leave the first one for the line itself. It writes
 * nothing: its {@link Owner} is asked. Used on the JavaFX Application Thread.
 */
public final class OpenLine extends VBox {
  private static final Log LOG = Log.of(OpenLine.class);
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass LATE = PseudoClass.getPseudoClass("late");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  /** How many lines of the text are shown: the page has the others. */
  private static final int LINES = 4;

  /** What the open line asks of the window. */
  public interface Owner {
    /** Checks a box or empties it. */
    void check(EntryLine line, BoxPlace box);

    /** Marks a task that is below the entry done, or opens it again. */
    void toggle(EntryInfo task);

    /** The actions of a line, in their order. */
    List<Action> actions(EntryLine line);

    /** Gives the keyboard to the lines. */
    void focusLines();

    /** Goes to the next line, which has the keyboard then; false if there is none. */
    boolean goOn();

    /** Closes the line. */
    void close();

    /** Has something in sight: the line, or a control that has the keyboard now. */
    void reveal(Node node);
  }

  /**
   * Something that can be done with an open line.
   *
   * @param key the same for the same action of any line, so that its button stays
   * @param name for a screen reader; the same as the text if this says enough
   * @param run gets the line, and the button for what opens beside it
   */
  public record Action(
      String key, String text, String name, boolean enabled, BiConsumer<EntryLine, Node> run) {}

  /** What was read of the entry. */
  private record Read(List<String> text, List<DateMark> dates, List<PageTask> tasks) {
    @Override
    public String toString() {
      return "Read[tasks=" + tasks.size() + "]";
    }
  }

  /** What that depends on. */
  private record Asked(EntryInfo entry, SessionState state) {
    boolean isLike(Asked other) {
      return entry == other.entry
          && state.today().equals(other.state.today())
          && state.preferences().equals(other.state.preferences());
    }

    @Override
    public String toString() {
      return "Asked[]";
    }
  }

  private final Messages messages;
  private final Owner owner;
  private final Background.Slot slot;
  private final Label text = new Label();
  private final VBox dates = new VBox();
  private final BooleanProperty boxesDisabled = new SimpleBooleanProperty(this, "boxesDisabled");
  private final TaskList tasks;
  private final FlowPane actions = new FlowPane();
  private final Map<String, Button> buttons = new HashMap<>();
  private EntryLine line;
  private Asked asked;

  public OpenLine(Background background, Messages messages, Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.slot = background.slot();
    this.tasks =
        new TaskList(
            messages,
            boxesDisabled,
            task -> {
              switch (task) {
                case PageTask.OfBox box -> owner.check(line, box.box());
                case PageTask.OfEntry entry -> owner.toggle(entry.entry());
              }
            },
            owner::focusLines);
    getStyleClass().add("open-line");
    text.getStyleClass().add("open-line-text");
    text.setWrapText(true);
    text.setMinHeight(USE_PREF_SIZE);
    dates.getStyleClass().add("open-line-dates");
    actions.getStyleClass().add("open-line-actions");
    getChildren().addAll(text, dates, tasks.node(), actions);
    showRead(new Read(List.of(), List.of(), List.of()));
    addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
    // The keys that something here has no use for are not those of the lines, nor is a click.
    addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode().isNavigationKey() || event.getCode().isWhitespaceKey()) {
            event.consume();
          }
        });
    addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
  }

  /**
   * Shows what is under a line. The text comes a moment later, as it is read in the background.
   *
   * @param writable whether what is in the file of the entry can be changed
   */
  public void show(EntryLine value, SessionState state, boolean writable) {
    boolean same = line != null && isSame(line.entry(), value.entry());
    line = value;
    boxesDisabled.set(!writable);
    showActions();
    Asked wanted = new Asked(value.entry(), state);
    if (asked != null && wanted.isLike(asked)) {
      return;
    }
    asked = wanted;
    if (!same) {
      // The text of another line is not left there.
      showRead(new Read(List.of(), List.of(), List.of()));
    }
    slot.submit(
        () -> read(wanted),
        found -> {
          if (asked == wanted) {
            found.ifPresent(this::showRead);
            if (getParent() != null) {
              owner.reveal(getParent());
            }
          }
        },
        failure -> LOG.error("An open line could not be read: {0}", LogValue.type(failure)));
  }

  /** Whether an entry is another state of the same one, as far as it matters here. */
  private static boolean isSame(EntryInfo before, EntryInfo now) {
    return before == now
        || before.file().path().equals(now.file().path())
            && before.title().equals(now.title())
            && before.outlinePath().equals(now.outlinePath());
  }

  /** The files may have changed since the line was made: the next lines have what is there now. */
  private Optional<Read> read(Asked wanted) {
    Optional<FileOutline> file = wanted.state().content().outline(wanted.entry().file().path());
    Optional<EntryInfo> entry =
        file.stream()
            .flatMap(outline -> outline.entries().stream())
            .filter(one -> one.entry() == wanted.entry().entry())
            .findFirst();
    return entry.map(one -> {
      PageContent page =
          PageContent.of(
              file.orElseThrow(),
              one,
              wanted.state().preferences(),
              messages,
              wanted.state().today());
      return new Read(
          page.firstLines(LINES, OpenLine::isText),
          page.title().facts().dates(),
          PageTask.of(page));
    });
  }

  /** The boxes and the entries below are listed by themselves. */
  private static boolean isText(PageRow row) {
    return !(row instanceof Heading) && !(row instanceof Body body && body.box().isPresent());
  }

  private void showRead(Read read) {
    text.setText(String.join("\n", read.text()));
    show(text, !read.text().isEmpty());
    dates
        .getChildren()
        .setAll(
            read.dates().isEmpty()
                ? List.of()
                : List.of(
                    new WordFlow(read.dates().stream().map(OpenLine::label).toArray(Node[]::new))));
    show(dates, !read.dates().isEmpty());
    if (read.tasks().isEmpty() && tasks.node().isFocusWithin()) {
      owner.focusLines();
    }
    tasks.show(read.tasks());
    show(tasks.node(), !read.tasks().isEmpty());
  }

  private static void show(Node node, boolean value) {
    node.setVisible(value);
    node.setManaged(value);
  }

  /** A date as the page of the entry says it. */
  private static Label label(DateMark date) {
    Label label = new Label(date.description());
    label.getStyleClass().add("page-date");
    label.pseudoClassStateChanged(SOON, date.tone() == DateMark.Tone.SOON);
    label.pseudoClassStateChanged(LATE, date.tone() == DateMark.Tone.LATE);
    label.pseudoClassStateChanged(OVERDUE, date.tone() == DateMark.Tone.OVERDUE);
    return label;
  }

  /** Asks again for the actions of the line. */
  public void showActions() {
    if (line == null) {
      return;
    }
    List<Node> wanted = new ArrayList<>();
    for (Action action : owner.actions(line)) {
      Button button = buttons.computeIfAbsent(action.key(), _ -> button());
      button.setText(action.text());
      button.setAccessibleText(action.name());
      button.setDisable(!action.enabled());
      button.setOnAction(_ -> action.run().accept(line, button));
      wanted.add(button);
    }
    if (!actions.getChildren().equals(wanted)) {
      actions.getChildren().setAll(wanted);
    }
  }

  private static Button button() {
    Button button = new Button();
    button.setMnemonicParsing(false);
    button.setMinWidth(USE_PREF_SIZE);
    button.getStyleClass().add("line-action");
    return button;
  }

  // --- The keyboard ----------------------------------------------------------

  /** What can have the keyboard, from the top. */
  private List<ButtonBase> stops() {
    return Stream.concat(
            tasks.node().isVisible() ? tasks.node().stops().stream() : Stream.empty(),
            actions.getChildren().stream()
                .filter(ButtonBase.class::isInstance)
                .map(ButtonBase.class::cast))
        .filter(stop -> !stop.isDisabled())
        .toList();
  }

  /** Gives the keyboard to the first control; false if nothing here can have it. */
  boolean focusFirst() {
    List<ButtonBase> all = stops();
    if (!all.isEmpty()) {
      go(all, 0);
    }
    return !all.isEmpty();
  }

  /** Gives the keyboard back to one of the controls, with its frame; false if it is not there. */
  boolean focus(Node control) {
    List<ButtonBase> all = stops();
    int at = all.indexOf(control);
    if (at >= 0) {
      go(all, at);
    }
    return at >= 0;
  }

  private void pressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    List<ButtonBase> all = stops();
    int at = all.indexOf(event.getTarget());
    if (at < 0) {
      return;
    }
    boolean inTasks = tasks.node().stops().contains(all.get(at));
    switch (event.getCode()) {
      case ESCAPE -> {
        owner.focusLines();
        owner.close();
      }
      case TAB -> {
        if (event.isShiftDown()) {
          go(all, at - 1);
        } else if (at + 1 < all.size()) {
          go(all, at + 1);
        } else if (!owner.goOn()) {
          // To what follows the lines.
          return;
        }
      }
      case LEFT -> go(all, at - 1);
      case RIGHT -> go(all, Math.min(at + 1, all.size() - 1));
      case UP, DOWN -> {
        if (inTasks) {
          return;
        }
      }
      case ENTER -> all.get(at).fire();
      default -> {
        return;
      }
    }
    event.consume();
  }

  private void go(List<ButtonBase> all, int to) {
    if (to < 0) {
      owner.focusLines();
    } else {
      ButtonBase wanted = all.get(to);
      // A focus that is only requested is not one of the keyboard, and has no frame.
      (to == 0 ? this : all.get(to - 1)).requestFocusTraversal(TraversalDirection.NEXT);
      if (!wanted.isFocused()) {
        wanted.requestFocus();
      }
      owner.reveal(wanted);
    }
  }
}
