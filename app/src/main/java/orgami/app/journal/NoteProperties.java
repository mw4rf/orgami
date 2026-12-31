package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import orgami.app.controls.PropertyEditor;
import orgami.app.controls.WordFlow;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.PropertyInput;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.journal.DayProperties;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The properties of the day in the head of its note (plan/UI.md §3): the name of each one of {@code
 * notes.daily.properties} with its value, or a dash. A value opens the {@link PropertyEditor} of
 * its type in its place. It is invisible as long as the preferences name none.
 *
 * <p>The values are found in the background; those of the same day stay meanwhile. It writes
 * nothing itself. Used on the JavaFX Application Thread.
 */
public final class NoteProperties extends WordFlow {
  private static final Log LOG = Log.of(NoteProperties.class);
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");
  private static final PseudoClass MISSING = PseudoClass.getPseudoClass("missing");
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
  private static final PseudoClass LONG = PseudoClass.getPseudoClass("long");
  private static final double WIDEST_TOOLTIP = 420;

  /** What the line asks of the window. */
  public interface Owner {
    /** Finds the properties of a day, off the JavaFX Application Thread. */
    List<DayProperties.Value> values(LocalDate day, SessionState state);

    /** Returns why the properties of a day cannot be changed, in words for the user. */
    Optional<String> obstacle(LocalDate day, SessionState state);

    /** Runs something once the text that is written may be left; else nothing happens. */
    void leave(Runnable then);

    /**
     * Gives a property of a day a value, or removes it. A day without a note gets one.
     *
     * @param done runs once, after the state of the files that has the value; if it is not written,
     *     the user knows why
     */
    void write(LocalDate day, String key, Optional<String> value, Runnable done);
  }

  /** What the values are made of; they are the same as long as this is. */
  private record Asked(LocalDate day, WorkspaceContent content, Preferences of, LocalDate today) {
    @Override
    public String toString() {
      return "Asked[" + day + "]";
    }
  }

  private final Messages messages;
  private final Owner owner;
  private final Background.Slot slot;
  private final List<Item> items = new ArrayList<>();

  /** Null as long as nothing is shown. */
  private Asked asked;

  /** Stays when nothing is shown any more: a write that ends then still has its item. */
  private LocalDate today = LocalDate.EPOCH;

  private Optional<String> obstacle = Optional.empty();
  private boolean busy;
  private boolean failed;

  /** Whether the first value gets the keyboard as soon as the values are known. */
  private boolean awaited;

  public NoteProperties(Background background, Messages messages, Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.slot = background.slot();
    getStyleClass().add("journal-properties");
    visible(false);
  }

  private void visible(boolean visible) {
    setVisible(visible);
    setManaged(visible);
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows the properties of a day in a state of the session.
   *
   * @param hasNotes whether the preferences want notes for days
   */
  void show(LocalDate day, boolean hasNotes, SessionState state) {
    List<String> names = state.preferences().notes().daily().properties();
    if (!hasNotes || names.isEmpty()) {
      hide();
      return;
    }
    obstacle = owner.obstacle(day, state);
    today = state.today();
    Asked wanted = new Asked(day, state.content(), state.preferences(), state.today());
    if (wanted.equals(asked)) {
      items.forEach(Item::update);
      return;
    }
    boolean same =
        asked != null
            && asked.day().equals(day)
            && names.equals(items.stream().map(item -> item.key).toList());
    asked = wanted;
    if (!same) {
      // The names are known: the head has its height before the values come.
      clear();
      names.forEach(name -> items.add(new Item(name, label(state.preferences(), name))));
      getChildren().setAll(items);
    }
    visible(true);
    busy = true;
    slot.submit(
        () ->
            owner.values(day, state).stream()
                .map(value -> property(state.preferences(), value))
                .toList(),
        this::show,
        failure -> {
          busy = false;
          failed = true;
          awaited = false;
          // The message of an exception may hold a text of a file.
          LOG.error("The properties of a day could not be read: {0}", LogValue.type(failure));
          items.forEach(item -> item.show(Optional.empty()));
        });
  }

  private void show(List<Property> found) {
    busy = false;
    failed = false;
    for (int i = 0; i < items.size(); i++) {
      items.get(i).show(Optional.of(found.get(i)));
    }
    if (awaited) {
      awaited = false;
      focusFirst();
    }
  }

  private void hide() {
    slot.cancel();
    busy = false;
    awaited = false;
    asked = null;
    clear();
    getChildren().clear();
    visible(false);
  }

  /** What is typed for a day is written for that day, though another one is shown. */
  private void clear() {
    items.forEach(Item::leave);
    items.clear();
  }

  private static Optional<TypedProperty> declared(Preferences preferences, String key) {
    return preferences.properties().stream()
        .filter(one -> one.key().equalsIgnoreCase(key))
        .findFirst();
  }

  private static String label(Preferences preferences, String key) {
    return declared(preferences, key).map(TypedProperty::label).orElse(key);
  }

  /** Whether orgami leaves the value of a property alone, as in the inspector. */
  public static boolean isReadOnly(Preferences preferences, String key) {
    return declared(preferences, key).filter(TypedProperty::readOnly).isPresent()
        || PropertyDefinition.declaredType(preferences.properties(), key)
            == TypedProperty.Type.UUID;
  }

  /** Makes of a value what the inspector makes of that of an entry. */
  private static Property property(Preferences preferences, DayProperties.Value value) {
    return new Property(
        value.key(),
        label(preferences, value.key()),
        value.cell().text().orElse(""),
        value.definition(),
        !value.cell().isInvalid(),
        isReadOnly(preferences, value.key()),
        Optional.empty());
  }

  boolean isReady() {
    return !busy;
  }

  boolean hasFailed() {
    return failed;
  }

  /** Gives the keyboard to the first value that can be changed, once the values are known. */
  public void focusFirst() {
    if (busy) {
      awaited = true;
      return;
    }
    items.stream().filter(Item::isEditable).findFirst().ifPresent(Item::focusValue);
  }

  // --- A property ------------------------------------------------------------

  /** A name and its value, or the editor in the place of the value. */
  private final class Item extends HBox {
    private final String key;
    private final String label;
    private final LocalDate day = asked.day();
    private final Label name = new Label();
    private final Button button = new Button();
    private final Label fixed = new Label();
    private final StackPane place = new StackPane();
    private Optional<Property> property = Optional.empty();

    /** What was given to be written, until it is known what the file then has. */
    private Optional<String> given = Optional.empty();

    /** How many writes have not ended. */
    private int writing;

    /** Null while the value is shown. */
    private PropertyEditor editor;

    private Tooltip tip;

    Item(String key, String label) {
      this.key = key;
      this.label = label;
      getStyleClass().add("journal-property");
      name.setText(label);
      name.getStyleClass().add("journal-property-name");
      name.setMinWidth(USE_PREF_SIZE);
      button.getStyleClass().add("journal-property-value");
      button.setMnemonicParsing(false);
      button.setWrapText(true);
      button.setMinHeight(USE_PREF_SIZE);
      button.setOnAction(_ -> owner.leave(this::edit));
      button.addEventFilter(
          KeyEvent.KEY_PRESSED,
          event -> {
            if (event.getCode() == KeyCode.ENTER) {
              event.consume();
              button.fire();
            }
          });
      fixed.getStyleClass().add("journal-property-value");
      fixed.setWrapText(true);
      fixed.setMinHeight(USE_PREF_SIZE);
      place.getStyleClass().add("journal-property-place");
      HBox.setHgrow(place, Priority.ALWAYS);
      getChildren().addAll(name, place);
      addEventFilter(KeyEvent.KEY_PRESSED, this::press);
      focusWithinProperty()
          .subscribe(within -> {
            if (!within) {
              // The editor may commit what it has at the same moment.
              Platform.runLater(this::closeIfLeft);
            }
          });
      update();
    }

    /**
     * @param now nothing if it could not be read
     */
    void show(Optional<Property> now) {
      property = now;
      if (writing == 0) {
        given = Optional.empty();
      }
      update();
    }

    /**
     * The pane asks for the height at the most width that this may have, where the words under a
     * field take fewer lines than in the width that it gets.
     */
    @Override
    protected double computePrefHeight(double width) {
      return super.computePrefHeight(width < 0 ? width : Math.min(width, prefWidth(-1)));
    }

    /** Shows what is known, and whether it can be changed. */
    void update() {
      if (editor != null) {
        if (isEditable() && editor.fits(property.get())) {
          showEditor();
          return;
        }
        close();
      }
      String text = given.or(() -> property.map(Property::value)).orElse("");
      String shown = property.isEmpty() ? " " : text.isBlank() ? dash() : text;
      boolean readOnly = property.filter(Property::readOnly).isPresent();
      button.setText(shown);
      fixed.setText(shown);
      Optional<String> notice =
          given.isPresent() ? Optional.empty() : property.flatMap(one -> input().notice(one));
      Optional<String> reason =
          readOnly ? Optional.of(messages.text("journal.property.read-only")) : obstacle;
      for (Node node : List.of(button, fixed)) {
        node.pseudoClassStateChanged(MISSING, text.isBlank());
        node.pseudoClassStateChanged(INVALID, notice.isPresent());
        node.pseudoClassStateChanged(WAITING, given.isPresent());
        node.setAccessibleText(
            text.isBlank()
                ? label + " " + dash() + ", " + messages.text("inspector.none")
                : label + ", " + text);
        node.setAccessibleHelp(
            notice.or(() -> reason).orElseGet(() -> messages.text("journal.property.edit")));
      }
      button.setDisable(!isEditable());
      explain(notice.or(() -> reason));
      put(readOnly ? fixed : button);
    }

    private String dash() {
      return messages.text("journal.property.none");
    }

    /** What is disabled has no tooltip of its own. */
    private void explain(Optional<String> words) {
      if (tip != null) {
        Tooltip.uninstall(this, tip);
        tip = null;
      }
      words.ifPresent(text -> {
        tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(WIDEST_TOOLTIP);
        Tooltip.install(this, tip);
      });
    }

    private void put(Node node) {
      if (!place.getChildren().equals(List.of(node))) {
        place.getChildren().setAll(node);
      }
    }

    boolean isEditable() {
      return obstacle.isEmpty() && property.filter(one -> !one.readOnly()).isPresent();
    }

    void focusValue() {
      if (editor != null) {
        editor.requestFocus();
      } else {
        button.requestFocus();
      }
    }

    private PropertyInput input() {
      return new PropertyInput(messages, today);
    }

    // --- The editor ----------------------------------------------------------

    private void edit() {
      if (getScene() == null || !isEditable()) {
        return;
      }
      Property now = property.get();
      // A draft that is given up would be committed as its field loses the keyboard.
      Consumer<Optional<String>> commit =
          value -> {
            if (editor != null) {
              write(value);
            }
          };
      PropertyEditor made =
          new PropertyEditor(messages, input(), now, value -> commit.accept(Optional.of(value)));
      made.setOnEmptied(() -> commit.accept(Optional.empty()));
      made.pseudoClassStateChanged(
          LONG,
          now.definition().type() == TypedProperty.Type.TEXT
              || now.definition().type() == TypedProperty.Type.URL);
      editor = made;
      showEditor();
      explain(Optional.empty());
      put(made);
      made.requestFocus();
      made.openChoices(() ->
          // What was chosen is told after this.
          Platform.runLater(() -> {
            if (editor == made) {
              closeAndFocus();
            }
          }));
    }

    private void showEditor() {
      Property now = property.get();
      editor.show(input(), now, now.value().isEmpty(), true);
    }

    private void press(KeyEvent event) {
      if (editor == null) {
        return;
      }
      if (event.getCode() == KeyCode.ESCAPE
          || event.getCode() == KeyCode.ENTER && !editor.isDraft() && editor.isField()) {
        event.consume();
        closeAndFocus();
      }
    }

    private void write(Optional<String> value) {
      boolean focused = hasFocusOwner();
      given = Optional.of(value.orElse(""));
      writing++;
      if (focused) {
        closeAndFocus();
      } else {
        close();
        update();
      }
      owner.write(
          day,
          key,
          value,
          () -> {
            writing--;
            // Else the values that are on their way say what there is.
            if (writing == 0 && !busy) {
              given = Optional.empty();
              update();
            }
          });
    }

    private void close() {
      editor = null;
    }

    private void closeAndFocus() {
      PropertyEditor closed = editor;
      close();
      update();
      if (closed != null) {
        button.requestFocus();
      }
    }

    /** What was not changed is a value again; what cannot be written stays, with the reason. */
    private void closeIfLeft() {
      if (editor == null || hasFocusOwner() || editor.isDraft()) {
        return;
      }
      close();
      update();
    }

    /**
     * Whether the keyboard comes back here, though another window or a menu may have it for a
     * while. A field that has just lost it to another control is not asked.
     */
    private boolean hasFocusOwner() {
      Node one = getScene() == null ? null : getScene().getFocusOwner();
      while (one != null && one != this) {
        one = one.getParent();
      }
      return one != null;
    }

    /** The item is to go. */
    void leave() {
      if (editor != null) {
        editor.commit();
      }
    }
  }
}
