package orgami.app.views.preferences;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.session.ConnectionState;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.ConnectionCheck.Line;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.git.ConnectionCheck.State;
import orgami.engine.git.GitEnvironment.Outcome;
import orgami.engine.preferences.GitPreferences;

/**
 * The check of the connection: a button, then a line for each thing that it looks at, which holds
 * or says what to do. What git itself says of a failure is there to be read, folded at first.
 */
final class ConnectionSection implements Section {
  /**
   * What the section needs of the application.
   *
   * @param state where the check is
   * @param git the preferences that apply
   * @param check starts a check
   * @param create asks whether a repository is to be made, in the main window
   */
  record Source(
      ObservableValue<ConnectionState> state,
      ObservableValue<GitPreferences> git,
      Runnable check,
      Runnable create) {}

  private static final double DETAILS_LINES = 6;

  private final Source source;
  private final Messages messages;
  private final Button check;
  private final Label note = label("", "preference-text");
  private final VBox lines = new VBox();
  private final VBox box;
  private final ChangeListener<Object> listener = (_, _, _) -> refresh();

  /** What the lines show; null before any. */
  private Report shown;

  ConnectionSection(Source source, Messages messages) {
    this.source = source;
    this.messages = messages;
    check = new Button(messages.text("connection.check"));
    check.setMinWidth(Region.USE_PREF_SIZE);
    check.setOnAction(_ -> source.check().run());
    HBox.setHgrow(note, Priority.ALWAYS);
    HBox head = new HBox(check, note);
    head.getStyleClass().add("connection-head");
    lines.getStyleClass().add("connection-lines");
    lines.managedProperty().bind(lines.visibleProperty());
    box = new VBox(label(messages.text("connection.intro"), "preference-hint"), head, lines);
    box.getStyleClass().add("connection");
    source.state().addListener(listener);
    source.git().addListener(listener);
    refresh();
  }

  @Override
  public Node node() {
    return box;
  }

  Button button() {
    return check;
  }

  @Override
  public void refresh() {
    ConnectionState state = source.state().getValue();
    GitPreferences git = source.git().getValue();
    Report report = state.about(git).orElse(null);
    // It keeps the focus while it runs, and starts no second one.
    check.setDisable(!git.enabled());
    note.setText(
        !git.enabled()
            ? messages.text("connection.off")
            : state.running()
                ? messages.text("connection.running")
                : report == null
                    ? ""
                    : messages.text(report.isGood() ? "connection.good" : "connection.not-good"));
    if (report != shown) {
      shown = report;
      lines
          .getChildren()
          .setAll(
              report == null
                  ? List.of()
                  : report.lines().stream().map(line -> node(line, report, state)).toList());
    }
    lines.setVisible(report != null);
    lines.setDisable(state.running());
  }

  private Node node(Line line, Report report, ConnectionState state) {
    String kind =
        switch (line.state()) {
          case State.Holds _ -> "holds";
          case State.Fails _ -> "fails";
          case State.NotReached _ -> "not-reached";
        };
    // The word says it, the colour only repeats it.
    Label sign = label(messages.text("connection.state." + kind), "connection-sign");
    sign.setMinWidth(Region.USE_PREF_SIZE);
    HBox signPlace = new HBox(sign);
    signPlace.getStyleClass().add("connection-sign-place");
    signPlace.setMinWidth(Region.USE_PREF_SIZE);
    VBox words = new VBox(label(title(line.item()), "connection-item"));
    words.getStyleClass().add("connection-words");
    HBox.setHgrow(words, Priority.ALWAYS);
    switch (line.state()) {
      case State.Holds _ ->
          words.getChildren().add(label(fact(line.item(), report), "connection-fact"));
      case State.Fails(Failure failure) -> {
        String name = kebab(failure);
        words
            .getChildren()
            .addAll(
                label(messages.text("connection.failure." + name), "connection-reason"),
                label(messages.text("connection.help." + name), "connection-fact"));
        if (failure == Failure.NO_REPOSITORY && state.mayCreate()) {
          Button create = new Button(messages.text("command.create-repository"));
          create.setOnAction(_ -> source.create().run());
          words.getChildren().add(create);
        }
        if (!line.details().isEmpty()) {
          words.getChildren().addAll(details(line.details()));
        }
      }
      case State.NotReached _ ->
          words
              .getChildren()
              .add(label(messages.text("connection.not-reached"), "connection-fact"));
    }
    HBox row = new HBox(signPlace, words);
    row.getStyleClass().addAll("connection-line", kind);
    return row;
  }

  private String title(Item item) {
    return messages.text("connection.item." + kebab(item));
  }

  private String fact(Item item, Report report) {
    return switch (item) {
      case GIT ->
          messages.text(
              "connection.fact.git",
              report
                  .version()
                  .map(version -> version.major() + "." + version.minor() + "." + version.patch())
                  .orElse(""),
              report.program().map(Object::toString).orElse("git"));
      case ENVIRONMENT ->
          messages.text(
              report.environment() == Outcome.READ
                  ? "connection.fact.environment-read"
                  : "connection.fact.environment-inherited");
      case REPOSITORY -> messages.text("connection.fact.repository", report.directory().toString());
      case UPSTREAM -> messages.text("connection.fact.upstream", report.upstream().orElse(""));
      case REMOTE -> messages.text("connection.fact.remote");
    };
  }

  /** The words of git, which can be selected and copied. */
  private List<Node> details(String text) {
    TextArea area = new TextArea(text);
    area.setEditable(false);
    area.setWrapText(true);
    area.setPrefRowCount((int) Math.min(DETAILS_LINES, text.lines().count() + 1));
    area.setMinHeight(Region.USE_PREF_SIZE);
    area.setAccessibleText(messages.text("connection.details.name"));
    area.getStyleClass().add("connection-details");
    ToggleButton toggle = new ToggleButton(messages.text("connection.details"));
    toggle.getStyleClass().add("connection-details-button");
    area.visibleProperty().bind(toggle.selectedProperty());
    area.managedProperty().bind(area.visibleProperty());
    return List.of(toggle, area);
  }

  @Override
  public void close() {
    source.state().removeListener(listener);
    source.git().removeListener(listener);
  }

  private static String kebab(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    return label;
  }

  // For the tests.

  /** The lines as they read, each with its sign, title and sentences. */
  List<String> texts() {
    return lines.getChildren().stream()
        .map(row -> String.join(" | ", labels(row).map(Label::getText).toList()))
        .toList();
  }

  private static Stream<Label> labels(Node node) {
    return node instanceof Label label
        ? Stream.of(label)
        : node instanceof HBox || node instanceof VBox
            ? ((Pane) node).getChildren().stream().flatMap(ConnectionSection::labels)
            : Stream.of();
  }
}
