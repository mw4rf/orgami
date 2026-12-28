package orgami.app.spike.editor;

import java.net.URL;
import java.util.List;
import java.util.stream.IntStream;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import orgami.app.spike.editor.text.OrgDrawer;
import orgami.app.spike.editor.text.SampleNote;

/** Prototype of the note editor (M0-T07): a window to try by hand, or a measurement. */
public final class NoteEditorSpike {
  private NoteEditorSpike() {}

  /** Exit status: 0 success, 1 failure, 2 wrong arguments. */
  public static void main(String[] args) {
    if (List.of(args).contains("--help")) {
      System.out.print(SpikeOptions.USAGE);
      return;
    }
    SpikeOptions options;
    try {
      options = SpikeOptions.parse(List.of(args));
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      System.err.print(SpikeOptions.USAGE);
      System.exit(2);
      return;
    }
    // Settings that JavaFX reads once, when it starts.
    if (options.headless()) {
      System.setProperty("glass.platform", "headless");
      System.setProperty("prism.order", "sw");
    }
    if (options.measure()) {
      Platform.startup(() -> Platform.setImplicitExit(false));
      try {
        new LatencyMeasurement(options).run();
        System.exit(0);
      } catch (RuntimeException | Error e) {
        e.printStackTrace();
        System.exit(1);
      }
    } else {
      Platform.startup(() -> open(options));
    }
  }

  private static void open(SpikeOptions options) {
    Candidate candidate = options.candidates().getFirst();
    OrgEditor editor = candidate.create();
    KeyLayer keys = new KeyLayer(editor);
    editor.load(SampleNote.text(options.lines()));

    Button fold = new Button("Fold or unfold the drawer");
    fold.setOnAction(event -> toggleDrawer(editor));
    Button foldAll = new Button("Fold all drawers");
    foldAll.setOnAction(event ->
        IntStream.range(0, editor.lineCount())
            .filter(line -> !editor.isHidden(line))
            .forEach(line ->
                OrgDrawer.last(editor::line, editor.lineCount(), line)
                    .ifPresent(last -> editor.fold(line, last))));
    Button undo = new Button("Undo");
    undo.setOnAction(event -> editor.undo());
    ChoiceBox<KeyProfile> profile = new ChoiceBox<>();
    profile.getItems().setAll(KeyProfile.values());
    profile
        .valueProperty()
        .subscribe(value -> keys.setProfile(value == null ? options.keys() : value));
    profile.setValue(options.keys());
    ToolBar bar = new ToolBar(fold, foldAll, undo, new Label("Keys"), profile);
    bar.getItems().forEach(node -> node.setFocusTraversable(false));

    BorderPane root = new BorderPane(editor.view());
    root.setTop(bar);
    Stage stage = new Stage();
    stage.setTitle("orgami note editor prototype: " + candidate.label());
    stage.setScene(scene(root, 900, 700));
    stage.show();
    editor.keyTarget().requestFocus();
  }

  private static void toggleDrawer(OrgEditor editor) {
    int line = editor.caret().line();
    if (line + 1 < editor.lineCount() && editor.isHidden(line + 1)) {
      editor.unfold(line);
    } else {
      OrgDrawer.last(editor::line, editor.lineCount(), line)
          .ifPresent(last -> editor.fold(line, last));
    }
    editor.keyTarget().requestFocus();
  }

  /** A scene with the stylesheet of the application that matches the system appearance. */
  static Scene scene(Parent root, double width, double height) {
    Scene scene = new Scene(root, width, height);
    String editorStyles = resource("/orgami/app/spike/editor/note-editor.css");
    scene
        .getPreferences()
        .colorSchemeProperty()
        .subscribe(scheme -> scene.getStylesheets().setAll(themeStyles(scheme), editorStyles));
    return scene;
  }

  private static String themeStyles(ColorScheme scheme) {
    return resource(
        "/orgami/app/shell/" + (scheme == ColorScheme.DARK ? "dark" : "light") + ".css");
  }

  private static String resource(String path) {
    URL url = NoteEditorSpike.class.getResource(path);
    if (url == null) {
      throw new IllegalStateException("Missing resource " + path);
    }
    return url.toExternalForm();
  }
}
