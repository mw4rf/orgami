package orgami.app.views;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.model.EventSource;
import orgami.app.model.ReminderGroups;
import orgami.app.model.RowIntent;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemReminder;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The reminders of the system that are to do, whatever their date, by list (plan/UI.md §16). They
 * are only read here: no row is selected, and no command applies to one. Used on the JavaFX
 * Application Thread.
 */
public final class SystemRemindersPage {
  private static final Log LOG = Log.of(SystemRemindersPage.class);

  /**
   * Why there is nothing to show, in place of the list.
   *
   * @param text may be empty
   * @param action what can be done, if anything
   */
  public record Nothing(String title, String text, Optional<Action> action) {}

  /** A button. */
  public record Action(String name, Runnable run) {}

  private final Messages messages;
  private final Background.Slot slot;
  private final EventSource source;
  private final Supplier<Nothing> nothing;
  private final AgendaListView list;
  private final StackPane root = new StackPane();

  /** What is said in place of the list; null while the list is there. */
  private Nothing said;

  private Button button;

  private LocalDate today = LocalDate.EPOCH;
  private boolean showDone;

  /** As long as the application runs. */
  private boolean doneOpen;

  private boolean ready;
  private boolean failed;

  /**
   * @param nothing says why there is no reminder, when there is none
   * @param open shows a reminder beside its row
   */
  public SystemRemindersPage(
      Background background,
      Messages messages,
      EventSource source,
      Supplier<Nothing> nothing,
      BiConsumer<SystemReminder, Node> open) {
    this.messages = messages;
    this.slot = background.slot();
    this.source = source;
    this.nothing = nothing;
    this.list = new AgendaListView(messages);
    list.setAccessibleText(messages.text("system-reminders.list"));
    list.setSortable(false);
    list.setHandler(intent -> {
      switch (intent) {
        case RowIntent.ShowReminder(SystemReminder reminder) ->
            open.accept(reminder, list.intentSource().orElse(list));
        case RowIntent.FoldReminders(boolean wanted) -> {
          if (doneOpen != wanted) {
            doneOpen = wanted;
            load();
          }
        }
        // There is no entry here.
        default -> {}
      }
    });
    root.getStyleClass().add("system-reminders-page");
    root.setMinSize(0, 0);
    root.getChildren().add(list);
  }

  public Node node() {
    return root;
  }

  public AgendaListView list() {
    return list;
  }

  /** Whether what was asked for last is there. */
  public boolean isReady() {
    return ready;
  }

  /** Whether the page could not be made; the log says what. */
  public boolean hasFailed() {
    return failed;
  }

  /**
   * Shows what the source has now.
   *
   * @param showDone whether those that were done lately are there too, folded
   */
  public void show(LocalDate today, boolean showDone) {
    this.today = today;
    this.showDone = showDone;
    load();
  }

  /** What is there stays until the new list is ready, and then keeps its place. */
  private void load() {
    ready = false;
    List<SystemReminder> reminders = source.allReminders();
    List<CalendarInfo> calendars = source.calendars();
    LocalDate day = today;
    boolean withDone = showDone;
    boolean open = doneOpen;
    slot.submit(
        () -> ReminderGroups.of(reminders, calendars, day, withDone, open, messages),
        found -> {
          ready = true;
          failed = false;
          list.show(found);
          say(found.size() == 0 ? nothing.get() : null);
        },
        failure -> {
          // The message of an exception may contain a text of a reminder.
          LOG.error("The page of the reminders could not be made: {0}", LogValue.type(failure));
          ready = true;
          failed = true;
          list.statusProperty().set(AgendaListView.Status.FAILED);
          say(null);
        });
  }

  private void say(Nothing value) {
    if (value == null ? said == null : said != null && isSame(value, said)) {
      said = value;
      return;
    }
    boolean focused = hasFocus();
    said = value;
    button = null;
    if (value != null) {
      value
          .action()
          .ifPresent(action -> {
            button = new Button(action.name());
            button.getStyleClass().add("primary-button");
            // The one of the last answer, which may do something else under the same name.
            button.setOnAction(_ -> said.action().orElseThrow().run().run());
          });
    }
    list.setVisible(value == null);
    root.getChildren()
        .setAll(
            value == null
                ? List.of(list)
                : List.of(
                    list,
                    new MessagePane(
                        value.title(),
                        value.text(),
                        button == null ? new Node[0] : new Node[] {button})));
    if (focused) {
      focus();
    }
  }

  private static boolean isSame(Nothing one, Nothing other) {
    return one.title().equals(other.title())
        && one.text().equals(other.text())
        && one.action().map(Action::name).equals(other.action().map(Action::name));
  }

  private boolean hasFocus() {
    for (Node node = root.getScene() == null ? null : root.getScene().getFocusOwner();
        node != null;
        node = node.getParent()) {
      if (node == root) {
        return true;
      }
    }
    return false;
  }

  /** Puts the keyboard in the list, or on the button that is in its place. */
  public void focus() {
    if (button != null) {
      button.requestFocus();
    } else if (said == null) {
      list.requestFocus();
    } else {
      root.getScene().getRoot().requestFocus();
    }
  }
}
