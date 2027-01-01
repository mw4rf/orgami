package orgami.app.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.FileNames;
import orgami.app.model.FirstLook;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.engine.preferences.PreferenceProblem;
import orgami.store.ReadOnlyReason;
import orgami.store.ScanProblem;

/** The pages that explain where the application is instead of showing entries. */
public final class Pages {
  /** So many words say enough, and fit in a window. */
  private static final int WORDS = 40;

  /** Errors after these often come from them. */
  private static final int ERRORS = 5;

  private final Commands commands;
  private final Messages messages;

  public Pages(Commands commands, Messages messages) {
    this.commands = commands;
    this.messages = messages;
  }

  // --- Before there are files ------------------------------------------------

  /** Before a folder is chosen. */
  public Node welcome() {
    return new MessagePane(
        messages.text("empty.workspace.title"),
        messages.text("empty.workspace.text"),
        choose(),
        plain(CommandId.IMPORT_SETTINGS));
  }

  /** The folders were read and hold nothing to show. */
  public Node noFile(SessionState state) {
    return new MessagePane(
        messages.text("empty.files.title"),
        messages.text(
            "empty.files.text",
            state.content().roots().stream().map(Path::toString).collect(Collectors.joining(", ")),
            String.join(", ", state.preferences().workspace().include())),
        choose());
  }

  // --- What went wrong -------------------------------------------------------

  /**
   * Explains everything that kept a folder or the preferences from being read.
   *
   * @param defaults whether the preferences that apply are those without any file
   * @param checked ends a problem that is {@link SessionProblem#open}, and is told what to do if
   *     that fails
   * @param retry looks at the folders again
   * @param proceed leaves the page; null if there is nothing else to show
   */
  public Node problems(
      SessionState state,
      boolean defaults,
      BiConsumer<SessionProblem, Runnable> checked,
      Runnable retry,
      Runnable proceed) {
    VBox page = page(messages.text("problems.title"));
    if (state.hasInvalidPreferences()) {
      section(
          page,
          messages.text("problems.preferences.title"),
          messages.text(defaults ? "problems.preferences.text" : "problems.preferences.kept"));
      list(page, state, PreferenceProblem.Severity.ERROR);
    } else if (state.preferenceProblemCount() > 0) {
      section(
          page, messages.text("problems.warnings.title"), messages.text("problems.warnings.text"));
      list(page, state, PreferenceProblem.Severity.WARNING);
    }
    for (SessionProblem problem : state.problems()) {
      String key = "session.problem." + problem.kind().key();
      section(
          page,
          messages.text(key + ".title"),
          problem
              .stopped()
              .map(command ->
                  WriteTexts.stopped(
                      command, file -> FileNames.of(state.content().roots(), file), messages))
              .orElseGet(() -> messages.text(key + ".text", problem.detail())));
      if (problem.open().isPresent()) {
        check(page, problem, state.preferences().safety().dryRun(), checked);
      }
    }
    for (ScanProblem problem : state.content().problems()) {
      String key =
          "folder.problem."
              + switch (problem.kind()) {
                case MISSING_ROOT -> "missing";
                case UNREADABLE -> "unreadable";
                case LINK_TO_PARENT -> "link";
              };
      section(page, messages.text(key + ".title"), messages.text(key + ".text", problem.path()));
    }
    if (!state.hasInvalidPreferences()
        && state.preferenceProblems().size() > state.preferenceProblemCount()) {
      section(page, messages.text("problems.notes.title"), messages.text("problems.notes.text"));
      list(page, state, PreferenceProblem.Severity.NOTE);
    }
    List<Button> buttons = new ArrayList<>(List.of(choose()));
    buttons.add(button("problems.retry", retry));
    if (proceed != null) {
      buttons.add(button("problems.continue", proceed));
    }
    return scrolled(page, buttons);
  }

  /** What orgami tells until the user has looked at it. */
  private void check(
      VBox page,
      SessionProblem problem,
      boolean dryRun,
      BiConsumer<SessionProblem, Runnable> checked) {
    Label about =
        text(
            messages.text(dryRun ? "problems.checked.dry-run" : "problems.checked.text"),
            "page-text");
    Button button = new Button(messages.text("problems.checked"));
    button.getStyleClass().add("problem-checked");
    button.setAccessibleHelp(messages.text("session.problem." + problem.kind().key() + ".title"));
    button.setDisable(dryRun);
    button.setOnAction(_ -> {
      button.setDisable(true);
      checked.accept(
          problem,
          () -> {
            about.setText(messages.text("problems.checked.failed"));
            button.setDisable(false);
            button.requestFocus();
          });
    });
    page.getChildren().addAll(about, button);
  }

  private void list(VBox page, SessionState state, PreferenceProblem.Severity severity) {
    List<PreferenceProblem> found =
        state.preferenceProblems().stream()
            .filter(problem -> problem.severity() == severity)
            .toList();
    found.stream()
        .limit(ERRORS)
        .forEach(problem ->
            page.getChildren()
                .add(
                    text(
                        messages.text(
                            "problems.preferences.error",
                            problem.line(),
                            problem.column(),
                            Phrases.withPath(problem, messages)),
                        "page-detail")));
    if (found.size() > ERRORS) {
      page.getChildren()
          .add(text(messages.count("problems.more", found.size() - ERRORS), "page-detail"));
    }
  }

  // --- First look ------------------------------------------------------------

  /** Tells what the files use that the preferences do not know. Nothing is changed. */
  public Node firstLook(FirstLook look, SessionState state, Runnable proceed) {
    VBox page =
        page(
            messages.text(
                "first.title",
                messages.count("count.files", state.content().files().size()),
                messages.count("count.entries", state.content().entryCount())));
    page.getChildren().add(text(messages.text("first.text"), "page-text"));
    if (look.keywords().isEmpty() && look.tags().isEmpty()) {
      page.getChildren().add(text(messages.text("first.nothing"), "page-text"));
    }
    words(page, "first.keywords", look.keywords());
    words(page, "first.tags", look.tags());
    if (!look.keywords().isEmpty() || !look.tags().isEmpty()) {
      page.getChildren().add(text(messages.text("first.how"), "page-text"));
    }
    Button next = button("first.continue", proceed);
    next.getStyleClass().add("primary-button");
    return scrolled(page, List.of(next));
  }

  private void words(VBox page, String key, List<FirstLook.Word> words) {
    if (words.isEmpty()) {
      return;
    }
    section(page, messages.text(key + ".title"), messages.text(key + ".text"));
    FlowPane flow = new FlowPane();
    flow.getStyleClass().add("word-flow");
    words.stream()
        .limit(WORDS)
        .forEach(word ->
            flow.getChildren()
                .add(
                    text(
                        messages.text("first.word", word.text(), messages.whole(word.count())),
                        "word")));
    page.getChildren().add(flow);
    if (words.size() > WORDS) {
      page.getChildren()
          .add(text(messages.count("problems.more", words.size() - WORDS), "page-detail"));
    }
  }

  // --- A file ----------------------------------------------------------------

  /** Says why a file cannot be written. */
  String text(ReadOnlyReason reason) {
    return ReadOnlyTexts.text(reason, messages);
  }

  // --- Parts -----------------------------------------------------------------

  private Button choose() {
    Button button = plain(CommandId.CHOOSE_WORKSPACE);
    button.getStyleClass().add("primary-button");
    return button;
  }

  private Button plain(CommandId id) {
    Command command = commands.get(id);
    Button button = new Button(command.title());
    button.disableProperty().bind(command.disabled());
    button.setOnAction(_ -> command.run());
    return button;
  }

  private Button button(String key, Runnable action) {
    Button button = new Button(messages.text(key));
    button.setOnAction(_ -> action.run());
    return button;
  }

  private static VBox page(String title) {
    VBox page = new VBox(text(title, "page-title"));
    page.getStyleClass().add("page");
    return page;
  }

  private static void section(VBox page, String title, String explanation) {
    page.getChildren().add(text(title, "page-heading"));
    if (!explanation.isEmpty()) {
      page.getChildren().add(text(explanation, "page-text"));
    }
  }

  private static Label text(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    return label;
  }

  private static Node scrolled(VBox page, List<Button> buttons) {
    if (!buttons.isEmpty()) {
      FlowPane actions = new FlowPane();
      actions.getStyleClass().add("page-actions");
      actions.getChildren().addAll(buttons);
      page.getChildren().add(actions);
    }
    ScrollPane scroll = new ScrollPane(page);
    scroll.getStyleClass().add("page-scroll");
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    return scroll;
  }
}
