package orgami.app.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
import orgami.app.model.FirstLook;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.store.FileSnapshot;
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

  /** What a file is, in numbers and words, until its outline can be shown. */
  public record FileSummary(
      Path path, String title, int entries, int open, int done, List<ReadOnlyReason> reasons) {
    /** Counts the entries of a file. Not on the JavaFX Application Thread. */
    public static FileSummary of(SessionState state, FileSnapshot file) {
      Background.requireBackground();
      Path path = file.path();
      String name = path.getFileName().toString();
      return state
          .content()
          .outline(path)
          .map(outline -> {
            int open = 0;
            int done = 0;
            for (var entry : outline.entries()) {
              switch (entry.state().orElse(null)) {
                case ACTIVE -> open++;
                case DONE -> done++;
                case null -> {}
              }
            }
            return new FileSummary(
                path,
                outline.file().settings().title().orElse(name),
                outline.entries().size(),
                open,
                done,
                file.readOnlyReasons());
          })
          .orElseGet(() -> new FileSummary(path, name, 0, 0, 0, file.readOnlyReasons()));
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "FileSummary[" + path + "]";
    }
  }

  // --- Before there are files ------------------------------------------------

  /** Before a folder is chosen. */
  public Node welcome() {
    return new MessagePane(
        messages.text("empty.workspace.title"), messages.text("empty.workspace.text"), choose());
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
   * @param retry looks at the folders again
   * @param proceed leaves the page; null if there is nothing else to show
   */
  public Node problems(SessionState state, Runnable retry, Runnable proceed) {
    VBox page = page(messages.text("problems.title"));
    if (state.hasInvalidPreferences()) {
      section(
          page,
          messages.text("problems.preferences.title"),
          messages.text(
              state.preferences().equals(Preferences.DEFAULTS)
                  ? "problems.preferences.text"
                  : "problems.preferences.kept"));
      list(page, state, PreferenceProblem.Severity.ERROR);
    } else if (!state.preferenceProblems().isEmpty()) {
      section(
          page, messages.text("problems.warnings.title"), messages.text("problems.warnings.text"));
      list(page, state, PreferenceProblem.Severity.WARNING);
    }
    for (SessionProblem problem : state.problems()) {
      String key = "session.problem." + problem.kind().key();
      section(page, messages.text(key + ".title"), messages.text(key + ".text", problem.detail()));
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
    List<Button> buttons = new ArrayList<>(List.of(choose()));
    buttons.add(button("problems.retry", retry));
    if (proceed != null) {
      buttons.add(button("problems.continue", proceed));
    }
    return scrolled(page, buttons);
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
                            problem.path().isEmpty()
                                ? problem.message()
                                : problem.path() + ": " + problem.message()),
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

  public Node file(FileSummary file) {
    VBox page = page(file.title());
    page.getChildren().add(text(file.path().toString(), "page-detail"));
    if (file.reasons().stream().noneMatch(reason -> reason instanceof ReadOnlyReason.NotUtf8)
        && file.reasons().stream()
            .noneMatch(reason -> reason instanceof ReadOnlyReason.NoFingerprint)) {
      page.getChildren()
          .add(
              text(
                  messages.text(
                      "file.counts",
                      messages.count("count.entries", file.entries()),
                      messages.count("count.open-tasks", file.open()),
                      messages.count("count.done-tasks", file.done())),
                  "page-text"));
    }
    if (!file.reasons().isEmpty()) {
      section(page, messages.text("file.read-only"), "");
      file.reasons().forEach(reason -> page.getChildren().add(text(text(reason), "page-text")));
    }
    page.getChildren().add(text(messages.text("file.outline-later"), "page-detail"));
    return scrolled(page, List.of());
  }

  private String text(ReadOnlyReason reason) {
    return switch (reason) {
      case ReadOnlyReason.NotUtf8(int offset) ->
          messages.text("read-only.not-utf8", messages.whole(offset + 1L));
      case ReadOnlyReason.NotLossless _ -> messages.text("read-only.not-lossless");
      case ReadOnlyReason.LoneCarriageReturns _ -> messages.text("read-only.carriage-returns");
      case ReadOnlyReason.TooLarge(long size, long limit) ->
          messages.text("read-only.too-large", kilobytes(size), kilobytes(limit));
      case ReadOnlyReason.OutsideRoots(Path real) -> messages.text("read-only.outside", real);
      case ReadOnlyReason.Archive _ -> messages.text("read-only.archive");
      case ReadOnlyReason.WriteProtected _ -> messages.text("read-only.protected");
      case ReadOnlyReason.NoFingerprint(String problem) ->
          messages.text("read-only.unreadable", problem);
    };
  }

  /** Rounded up, so that a file over the limit never shows the number of the limit. */
  private String kilobytes(long bytes) {
    return messages.whole((bytes + 1023) / 1024);
  }

  // --- Parts -----------------------------------------------------------------

  private Button choose() {
    Command command = commands.get(CommandId.CHOOSE_WORKSPACE);
    Button button = new Button(command.title());
    button.getStyleClass().add("primary-button");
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
