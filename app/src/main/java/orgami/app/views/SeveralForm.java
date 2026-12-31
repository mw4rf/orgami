package orgami.app.views;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.controls.PropertyEditor;
import orgami.app.controls.SpokenField;
import orgami.app.controls.TagPill;
import orgami.app.controls.WordFlow;
import orgami.app.i18n.Messages;
import orgami.app.model.DateMark;
import orgami.app.model.InspectorModel;
import orgami.app.model.InspectorModel.PriorityChoice;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.TagMark;
import orgami.app.model.PropertyInput;
import orgami.app.model.SeveralModel;
import orgami.app.model.SeveralModel.Offered;
import orgami.app.model.SeveralModel.Shared;
import orgami.app.model.SeveralModel.SharedProperty;
import orgami.app.theme.Icon;
import orgami.app.theme.Tint;
import orgami.app.write.Change;
import orgami.app.write.DateEditor;
import orgami.app.write.EachEntry.Command;
import orgami.app.write.EachEntry.Do;
import orgami.app.write.EachEntry.Impossible;
import orgami.app.write.EachEntry.Same;
import orgami.app.write.EachEntry.Wish;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.SetTags;
import orgami.engine.preferences.InspectorPreferences.Section;
import orgami.engine.settings.Settings;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The form of several entries: each field shows what they have in common, or says that they differ,
 * and changes all of them with one command. The titles and the texts are not here, as no two
 * entries want the same. Used on the JavaFX Application Thread.
 */
final class SeveralForm extends ScrollPane {
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");
  private static final Pattern BETWEEN_TAGS = Pattern.compile("[\\s:,]+");

  /** Changes the entries that are shown. */
  @FunctionalInterface
  interface Changer {
    void change(List<SelectedEntry> entries, Command command);
  }

  private final Messages messages;
  private final Changer changer;
  private final Label count = label("inspector-heading");
  private final Label remark = label("inspector-remark");
  private final ChoiceButton state;
  private final ChoiceButton priority;
  private final Tags tags;
  private final Button scheduled;
  private final Button deadline;
  private final VBox properties = new VBox();
  private final Map<String, PropertyRow> rows = new LinkedHashMap<>();
  private final ChoiceButton add;
  private final VBox addArea;

  /** Properties that the user is adding, by the form of their key in upper case. */
  private final Map<String, Property> added = new LinkedHashMap<>();

  private final InspectorSections sections;
  private SeveralModel model;
  private LocalDate today;

  SeveralForm(Messages messages, Changer changer, DateEditor dates) {
    this.messages = messages;
    this.changer = changer;
    state = new ChoiceButton(messages.text("inspector.state"));
    priority = new ChoiceButton(messages.text("inspector.priority"));
    tags = new Tags();
    scheduled = date(PlanningKeyword.SCHEDULED, dates);
    deadline = date(PlanningKeyword.DEADLINE, dates);
    add = new ChoiceButton(messages.text("inspector.property.add"));
    addArea = new VBox(add);
    getStyleClass().add("page-scroll");
    setFitToWidth(true);
    setHbarPolicy(ScrollBarPolicy.NEVER);
    state.getStyleClass().add("state-choice");
    properties.getStyleClass().add("inspector-lines");
    addArea.getStyleClass().add("inspector-lines");
    add.getStyleClass().add("quiet-button");
    Label heading = label("inspector-section");
    heading.setText(messages.text("inspector.properties"));
    VBox content = new VBox();
    sections =
        new InspectorSections(
            content,
            List.of(count, remark),
            Map.of(
                Section.STATE, List.of(row("inspector.state", state)),
                Section.PRIORITY, List.of(row("inspector.priority", priority)),
                Section.TAGS, List.of(row("inspector.tags", tags)),
                Section.DATES,
                    List.of(
                        row("inspector.scheduled", scheduled), row("inspector.deadline", deadline)),
                Section.PROPERTIES, List.of(heading, properties, addArea)));
    content.getStyleClass().add("inspector-form");
    content.setOnMousePressed(_ -> content.requestFocus());
    setContent(content);
  }

  /**
   * Shows the same entries as before, or others in a new form.
   *
   * @param wanted the parts that the user wants, of which several entries have some
   */
  void show(SeveralModel now, LocalDate today, List<Section> wanted) {
    sections.show(wanted);
    model = now;
    this.today = today;
    boolean enabled = !now.isLocked();
    count.setText(messages.count("inspector.several", now.entries().size()));
    remark.setText(
        now.isLocked()
            ? messages.text("inspector.several.locked")
            : messages.count("inspector.several.some-locked", now.locked()));
    visible(remark, now.locked() > 0);
    showState(enabled);
    showPriority(enabled);
    tags.show(enabled);
    showDate(scheduled, "inspector.scheduled", now.scheduled(), enabled);
    showDate(deadline, "inspector.deadline", now.deadline(), enabled);
    showProperties();
  }

  SeveralModel model() {
    return model;
  }

  /** Returns the field of a planned date, if the form has the dates. */
  Optional<Node> dateField(PlanningKeyword which) {
    return sections.isShown(Section.DATES)
        ? Optional.of(which == PlanningKeyword.DEADLINE ? deadline : scheduled)
        : Optional.empty();
  }

  /** Puts the keyboard where something is changed, and opens what there is to choose from. */
  void open(InspectorPane.Field field) {
    sections.open(field.section());
    switch (field) {
      case STATE -> open(state);
      case PRIORITY -> open(priority);
      case TAGS -> tags.typed.requestFocus();
      case PROPERTY -> open(add);
    }
  }

  static void open(ChoiceButton button) {
    button.requestFocus();
    button.show();
  }

  // --- State, priority, dates ------------------------------------------------

  private void showState(boolean enabled) {
    List<Choice> choices = new ArrayList<>();
    for (Offered<KeywordMark> one : model.states()) {
      Optional<String> word = Optional.of(one.value().word());
      choices.add(
          new Choice(
              messages,
              partly(one.value().word(), one.count()),
              one.value().key(),
              is(model.state(), KeywordMark::word, word),
              () -> choose(state, "set-state", entry -> state(entry, word))));
    }
    choices.add(
        new Choice(
            messages.text("inspector.state.none"),
            is(model.state(), KeywordMark::word, Optional.empty()),
            () -> choose(state, "set-state", entry -> state(entry, Optional.empty()))));
    Shared<Optional<KeywordMark>> shown = model.state();
    state.show(
        shown.common()
            ? shown.value().map(KeywordMark::word).orElse(messages.text("inspector.state.none"))
            : messages.text("inspector.several.differ"),
        choices);
    (shown.common() ? shown.value() : Optional.<KeywordMark>empty())
        .map(KeywordMark::tint)
        .orElse(Tint.NEUTRAL)
        .apply(state);
    ready(state, enabled);
  }

  /** Gives a state, which an entry may have already. */
  static Wish state(SelectedEntry entry, Optional<String> word) {
    return entry.info().keyword().equals(word) ? new Same() : new Do(Change.state(entry, word));
  }

  private void showPriority(boolean enabled) {
    List<Choice> choices = new ArrayList<>();
    for (Offered<PriorityChoice> one : model.priorities()) {
      choices.add(
          new Choice(
              partly(one.value().text(), one.count()),
              is(model.priority(), PriorityChoice::value, Optional.of(one.value().value())),
              () ->
                  choose(
                      priority,
                      "set-priority",
                      entry -> new Do(Change.priority(entry, Optional.of(one.value().value()))))));
    }
    choices.add(
        new Choice(
            messages.text("inspector.priority.none"),
            is(model.priority(), PriorityChoice::value, Optional.empty()),
            () ->
                choose(
                    priority,
                    "set-priority",
                    // Org refuses to remove what is not there.
                    entry ->
                        entry.info().entry().headline().priority().isPresent()
                            ? new Do(Change.priority(entry, Optional.empty()))
                            : new Same())));
    Shared<Optional<PriorityChoice>> shown = model.priority();
    priority.show(
        shown.common()
            ? shown
                .value()
                .map(PriorityChoice::text)
                .orElse(messages.text("inspector.priority.none"))
            : messages.text("inspector.several.differ"),
        choices);
    ready(priority, enabled);
  }

  private static <T, V> boolean is(
      Shared<Optional<T>> shown, Function<T, V> value, Optional<V> wanted) {
    return shown.common() && shown.value().map(value).equals(wanted);
  }

  /** Names something that is not for all the entries with the number of those that it is for. */
  private String partly(String name, int number) {
    return number == model.entries().size()
        ? name
        : messages.text(
            "inspector.several.partly",
            name,
            messages.whole(number),
            messages.whole(model.entries().size()));
  }

  private void choose(ChoiceButton button, String operation, Function<SelectedEntry, Wish> maker) {
    button.pseudoClassStateChanged(WAITING, true);
    change(operation, maker);
  }

  private void change(String operation, Function<SelectedEntry, Wish> maker) {
    changer.change(model.entries(), new Command(operation, maker));
  }

  private Button date(PlanningKeyword which, DateEditor dates) {
    Button button = new Button();
    button.getStyleClass().add("date-field");
    button.setMnemonicParsing(false);
    button.setMaxWidth(Double.MAX_VALUE);
    button.setOnAction(_ -> dates.edit(model.entries(), new DateEditor.Planned(which), button));
    return button;
  }

  private void showDate(
      Button button, String name, Shared<Optional<DateMark>> date, boolean enabled) {
    String none = messages.text("inspector.none");
    String differ = messages.text("inspector.several.differ");
    button.setText(date.common() ? date.value().map(DateMark::text).orElse(none) : differ);
    button.setAccessibleText(
        messages.text(name)
            + ", "
            + (date.common() ? date.value().map(DateMark::spoken).orElse(none) : differ));
    button.setDisable(!enabled);
  }

  // --- Tags ------------------------------------------------------------------

  /**
   * The tags of the entries, and what adds others or puts them in the place of all. What is typed
   * is not committed when the keyboard leaves the field: the user says which of the two it is.
   */
  private final class Tags extends VBox {
    private final WordFlow pills = new WordFlow();
    private final ChoiceButton offer = new ChoiceButton(messages.text("inspector.tags.add"));
    private final TextField typed = new SpokenField();
    private final Label wrong = label("field-problem");
    private final Label exclusive = label("inspector-faint");

    /** The tags that the last addition takes off, as one of their group came. */
    private Set<String> replaced = Set.of();

    private final Button addTyped = button("inspector.several.tags.add", () -> commit(false));
    private final Button replace = button("inspector.several.tags.replace", () -> commit(true));
    private final Button removeAll =
        button("inspector.several.tags.remove-all", () -> replace(List.of()));
    private final WordFlow buttons = new WordFlow(addTyped, replace, removeAll);

    Tags() {
      getStyleClass().add("inspector-lines");
      pills.getStyleClass().add("word-flow");
      buttons.getStyleClass().add("word-flow");
      offer.getStyleClass().add("quiet-button");
      typed.setPromptText(messages.text("inspector.tags.other"));
      typed.setAccessibleText(messages.text("inspector.tags.other"));
      typed.setOnAction(_ -> commit(false));
      typed.textProperty().addListener((_, _, _) -> typed());
      getChildren().addAll(pills, exclusive, offer, typed, wrong, buttons);
      typed();
    }

    private static Button button(String key, Runnable action, Messages messages) {
      Button button = new Button(messages.text(key));
      button.getStyleClass().add("quiet-button");
      button.setOnAction(_ -> action.run());
      return button;
    }

    private Button button(String key, Runnable action) {
      return button(key, action, messages);
    }

    private List<String> names() {
      return BETWEEN_TAGS
          .splitAsStream(typed.getText())
          .filter(tag -> !tag.isEmpty())
          .distinct()
          .toList();
    }

    private void typed() {
      visible(wrong, false);
      boolean any = !names().isEmpty();
      visible(addTyped, any);
      visible(replace, any);
      visible(removeAll, !any && model != null && !model.tags().isEmpty() && !model.isLocked());
    }

    private void commit(boolean instead) {
      List<String> names = names();
      if (names.isEmpty()) {
        return;
      }
      if (!names.stream().allMatch(SetTags::isTag)) {
        wrong.setText(messages.text("inspector.tags.invalid"));
        visible(wrong, true);
        return;
      }
      typed.clear();
      if (instead) {
        replace(names);
      } else {
        add(names);
      }
    }

    private void replace(List<String> names) {
      replaced = Set.of();
      set(_ -> names);
    }

    private void add(List<String> names) {
      replaced = new LinkedHashSet<>();
      for (SelectedEntry entry : model.entries()) {
        List<String> after = added(entry.info(), names);
        entry.info().ownTags().stream().filter(tag -> !after.contains(tag)).forEach(replaced::add);
      }
      set(entry -> added(entry, names));
    }

    private static List<String> added(EntryInfo entry, List<String> names) {
      return entry.file().settings().tags().added(entry.ownTags(), names);
    }

    private void remove(String name) {
      set(entry -> entry.ownTags().stream().filter(other -> !other.equals(name)).toList());
    }

    /** Says which tags went by themselves, those that no entry has any more. */
    private void showExclusive() {
      List<String> gone =
          replaced.stream()
              .filter(
                  name -> model.tags().stream().noneMatch(tag -> tag.value().name().equals(name)))
              .toList();
      visible(exclusive, !gone.isEmpty());
      exclusive.setText(messages.text("inspector.tags.exclusive", String.join(", ", gone)));
    }

    private void set(Function<EntryInfo, List<String>> wanted) {
      change(
          "set-tags",
          entry -> {
            List<String> names = wanted.apply(entry.info());
            return names.equals(entry.info().ownTags())
                ? new Same()
                : new Do(Change.tags(entry, names));
          });
    }

    void show(boolean enabled) {
      pills.getChildren().setAll(model.tags().stream().map(tag -> pill(tag, enabled)).toList());
      if (pills.getChildren().isEmpty()) {
        Label none = label("inspector-faint");
        none.setText(messages.text("inspector.none"));
        pills.getChildren().add(none);
      }
      List<String> shared =
          model.tags().stream()
              .filter(tag -> tag.count() == model.entries().size())
              .map(tag -> tag.value().name())
              .toList();
      Map<String, Optional<String>> keys = new LinkedHashMap<>();
      model.tags().forEach(tag -> keys.put(tag.value().name(), Optional.empty()));
      model.offeredTags().forEach(tag -> keys.put(tag.tag(), tag.key()));
      List<Choice> choices = new ArrayList<>();
      keys.forEach((name, key) ->
          choices.add(
              shared.contains(name)
                  ? new Choice(messages, name, key, true, () -> remove(name))
                  : new Choice(messages, name, key, false, () -> add(List.of(name)))));
      offer.show(messages.text("inspector.tags.offer"), choices);
      visible(offer, enabled && !choices.isEmpty());
      visible(typed, enabled);
      typed();
      showExclusive();
    }

    private Node pill(Offered<TagMark> tag, boolean enabled) {
      String name = tag.value().name();
      TagPill pill = new TagPill();
      pill.show(tag.value());
      HBox box =
          new HBox(pill) {
            @Override
            public double getBaselineOffset() {
              return pill.getLayoutY() + pill.getBaselineOffset();
            }

            /** The number takes a second line before the tag is cut. */
            @Override
            protected void layoutChildren() {
              double others = snappedLeftInset() + snappedRightInset();
              for (Node child : getChildren()) {
                if (child != pill) {
                  others += child.minWidth(-1) + getSpacing();
                }
              }
              pill.setMinWidth(Math.clamp(getWidth() - others, 0, pill.prefWidth(-1)));
              super.layoutChildren();
            }
          };
      box.getStyleClass().add("tag-line");
      if (tag.count() < model.entries().size()) {
        box.getChildren().add(number(tag.count()));
      }
      if (enabled) {
        Button remove = new Button();
        remove.setGraphic(Icon.CLOSE.node());
        remove.getStyleClass().addAll("icon-button", "small-button");
        // Else it is that of a text, which it has not, and is not the same each time.
        remove.setMinHeight(Region.USE_PREF_SIZE);
        remove.setAccessibleText(messages.text("inspector.tags.remove", name));
        remove.setOnAction(_ -> remove(name));
        box.getChildren().add(remove);
      }
      return box;
    }
  }

  /** Says for how many of the entries something is. */
  private Label number(int number) {
    Label label = label("inspector-faint");
    label.setText(
        messages.text(
            "inspector.several.number",
            messages.whole(number),
            messages.whole(model.entries().size())));
    return label;
  }

  // --- Properties ------------------------------------------------------------

  private void showProperties() {
    Map<String, SharedProperty> wanted = new LinkedHashMap<>();
    model.properties().forEach(one -> wanted.put(Settings.propertyKey(one.property().key()), one));
    added.keySet().removeAll(wanted.keySet());
    added.forEach((key, one) -> wanted.put(key, new SharedProperty(one, 0, true)));
    rows.keySet().retainAll(wanted.keySet());
    wanted.forEach((key, one) -> {
      PropertyRow row = rows.get(key);
      if (row == null || !row.editor.fits(one.property())) {
        row = new PropertyRow(one.property());
        rows.put(key, row);
      }
      row.show(one);
    });
    List<Node> nodes = wanted.keySet().stream().map(rows::get).collect(Collectors.toList());
    if (!properties.getChildren().equals(nodes)) {
      properties.getChildren().setAll(nodes);
    }
    List<Choice> choices = new ArrayList<>();
    for (Property one : model.addable()) {
      if (!one.readOnly() && !added.containsKey(Settings.propertyKey(one.key()))) {
        choices.add(new Choice(one.label(), false, () -> begin(one)));
      }
    }
    choices.add(new Choice(messages.text("inspector.property.other"), false, this::askName));
    add.show(messages.text("inspector.property.add"), choices);
    add.setDisable(model.isLocked());
  }

  /** Opens the editor of a property that no entry has yet. */
  private void begin(Property property) {
    String key = Settings.propertyKey(property.key());
    if (!rows.containsKey(key)) {
      added.put(key, property);
      showProperties();
    }
    rows.get(key).editor.requestFocus();
  }

  private void askName() {
    TextField name = new SpokenField();
    name.setPromptText(messages.text("inspector.property.name"));
    name.setAccessibleText(messages.text("inspector.property.name"));
    name.getStyleClass().add("property-name-field");
    Runnable end = () -> addArea.getChildren().setAll(add);
    name.setOnAction(_ -> {
      String key = name.getText().strip();
      end.run();
      if (!key.isEmpty()) {
        begin(InspectorModel.property(model.entries().getFirst().info(), key).with(""));
      }
    });
    name.focusedProperty()
        .addListener((_, _, focused) -> {
          if (!focused) {
            end.run();
          }
        });
    addArea.getChildren().setAll(name);
    name.requestFocus();
  }

  private void forget(Property property) {
    added.remove(Settings.propertyKey(property.key()));
    showProperties();
  }

  /** A property, the editor of its type, and what removes it from all the entries that have it. */
  private final class PropertyRow extends VBox {
    private final PropertyEditor editor;
    private final Label number = label("inspector-faint");
    private final Button remove = new Button();
    private Property property;

    PropertyRow(Property property) {
      this.property = property;
      getStyleClass().add("property-row");
      setAccessibleText(property.label());
      editor = new PropertyEditor(messages, input(), property, this::set);
      editor.setOnDropped(() -> {
        if (isAdded()) {
          forget(this.property);
        }
      });
      remove.setGraphic(Icon.CLOSE.node());
      remove.getStyleClass().addAll("icon-button", "small-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      remove.setMinHeight(Region.USE_PREF_SIZE);
      remove.setAccessibleText(messages.text("inspector.property.delete", property.label()));
      remove.setOnAction(_ -> delete());
      HBox.setHgrow(editor, Priority.ALWAYS);
      HBox line = new HBox(editor, remove);
      line.getStyleClass().add("property-line");
      Label name = label("field-name");
      name.setText(property.label());
      getChildren().addAll(name, line, number);
    }

    private PropertyInput input() {
      return new PropertyInput(messages, today);
    }

    private boolean isAdded() {
      return added.containsKey(Settings.propertyKey(property.key()));
    }

    void show(SharedProperty now) {
      property = now.property();
      boolean enabled = !model.isLocked() && !property.readOnly();
      editor.setPrompt(
          now.common() ? Optional.empty() : Optional.of(messages.text("inspector.several.differ")));
      editor.show(input(), property, isAdded() || !now.common(), enabled);
      boolean some = now.count() > 0 && now.count() < model.entries().size();
      if (some) {
        number.setText(
            messages.text(
                "inspector.several.number",
                messages.whole(now.count()),
                messages.whole(model.entries().size())));
      }
      visible(number, some);
      remove.setDisable(!isAdded() && !enabled);
    }

    private void set(String value) {
      String key = property.key();
      if (value.isBlank() && isAdded()) {
        forget(property);
        return;
      }
      change("set-property", entry -> SeveralForm.set(entry, key, value));
    }

    private void delete() {
      if (isAdded()) {
        forget(property);
        return;
      }
      remove.setDisable(true);
      String key = property.key();
      change("delete-property", entry -> remove(entry, key));
    }
  }

  /** The files of the entries may not want the same of a property. */
  private static Wish set(SelectedEntry entry, String key, String value) {
    Property own = InspectorModel.property(entry.info(), key);
    if (entry.info().ownProperty(key).isPresent() && own.value().equals(value)) {
      return new Same();
    }
    if (own.readOnly()) {
      return new Impossible("operation.property-read-only");
    }
    if (own.definition().parse(value).isEmpty()) {
      return new Impossible("operation.invalid-property-value");
    }
    return new Do(Change.property(entry, own.key(), value));
  }

  private static Wish remove(SelectedEntry entry, String key) {
    if (entry.info().ownProperty(key).isEmpty()) {
      return new Same();
    }
    return InspectorModel.property(entry.info(), key).readOnly()
        ? new Impossible("operation.property-read-only")
        : new Do(Change.withoutProperty(entry, key));
  }

  // --- Parts -----------------------------------------------------------------

  private HBox row(String key, Node editor) {
    Label name = label("field-name");
    name.setText(messages.text(key));
    name.setMinWidth(Region.USE_PREF_SIZE);
    HBox.setHgrow(editor, Priority.ALWAYS);
    HBox row = new HBox(name, editor);
    row.getStyleClass().add("inspector-row");
    return row;
  }

  private static void ready(ChoiceButton button, boolean enabled) {
    button.pseudoClassStateChanged(WAITING, false);
    button.setDisable(!enabled);
  }

  private static Label label(String styleClass) {
    Label label = new Label();
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    label.getStyleClass().add(styleClass);
    return label;
  }

  private static void visible(Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }
}
