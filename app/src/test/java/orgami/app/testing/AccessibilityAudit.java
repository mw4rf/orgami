package orgami.app.testing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Cell;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuBar;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.scene.shape.Path;
import javafx.scene.shape.Shape;
import javafx.scene.text.Text;
import javafx.scene.transform.Transform;

/**
 * Walks what a window shows and lists what hinders somebody who uses a screen reader, who uses no
 * mouse or who needs contrast. A finding says the page, the node and what is missing, never a text
 * of the page: it may come from the files (plan/TESTING.md §7).
 */
public final class AccessibilityAudit {
  /** What two ratios may differ by and still be the same. */
  static final double TOLERANCE = 0.15;

  /** WCAG 2.2, 1.4.3 for text and 1.4.11 for what is drawn. */
  private static final double TEXT = 4.5;

  private static final double DRAWN = 3;

  /** A letter is thinner than a pixel: larger, it has some with its whole colour. */
  private static final int SCALE = 2;

  /** More than a caret has, less than the frame of the smallest control. */
  private static final int RING_PIXELS = 30;

  /** What the caret of the editor has, which is all that says that a page of text is typed in. */
  private static final int CARET_PIXELS = 12;

  /** The start of a key of the messages, with another word after it. */
  private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]*(\\.[a-z0-9-]+)+");

  /** What has such a form and is no key: names of files. */
  private static final Pattern FILE = Pattern.compile(".*\\.(org|toml|ics|css|csv)");

  /** The states that change a colour; what is under the pointer is chance. */
  private static final Set<String> STATES =
      Set.of(
          "chosen",
          "current",
          "deadline",
          "done",
          "highest",
          "invalid",
          "late",
          "outside",
          "overdue",
          "past",
          "problem",
          "section",
          "selected",
          "soon",
          "stale",
          "today",
          "unavailable",
          "weekend");

  private static final Set<AccessibleRole> NO_ROLE =
      Set.of(AccessibleRole.NODE, AccessibleRole.PARENT);

  private final SortedSet<String> names = new TreeSet<>();
  private final SortedSet<String> keys = new TreeSet<>();
  private final SortedSet<String> sizes = new TreeSet<>();
  private final SortedSet<String> contrast = new TreeSet<>();
  private final Map<String, Double> ratios = new HashMap<>();
  private final Set<Node> read = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Set<String> ringed = new HashSet<>();
  private int texts;

  public SortedSet<String> names() {
    return names;
  }

  public SortedSet<String> keys() {
    return keys;
  }

  public SortedSet<String> sizes() {
    return sizes;
  }

  public SortedSet<String> contrast() {
    SortedSet<String> all = new TreeSet<>(contrast);
    ratios.forEach(
        (what, ratio) -> all.add(what + " " + String.format(Locale.ROOT, "%.2f:1", ratio)));
    return all;
  }

  /** The contrasts of texts and icons alone: the frames of controls are fainter on purpose. */
  public List<String> unreadable() {
    return contrast().stream().filter(finding -> !finding.startsWith("frame ")).toList();
  }

  // --- Nodes -----------------------------------------------------------------

  /** The nodes of a page. Those that a control of JavaFX is made of are left out. */
  private static Stream<Node> nodes(Node node) {
    // The menus are those of the system where it has them.
    if (!node.isVisible() || node instanceof ScrollBar || node instanceof MenuBar) {
      return Stream.of();
    }
    boolean whole = node instanceof TextInputControl || node instanceof ComboBoxBase<?>;
    return Stream.concat(
        Stream.of(node),
        node instanceof Parent parent && !whole
            ? parent.getChildrenUnmodifiable().stream().flatMap(AccessibilityAudit::nodes)
            : Stream.of());
  }

  private static Stream<Node> everything(Node node) {
    return !node.isVisible() || node instanceof MenuBar
        ? Stream.of()
        : Stream.concat(
            Stream.of(node),
            node instanceof Parent parent
                ? parent.getChildrenUnmodifiable().stream().flatMap(AccessibilityAudit::everything)
                : Stream.of());
  }

  /** The part of a node that is not cut by what it is in, in the scene; empty if none is. */
  private static Bounds visible(Node node) {
    Bounds bounds = node.localToScene(node.getLayoutBounds());
    Scene scene = node.getScene();
    bounds = common(bounds, new BoundingBox(0, 0, scene.getWidth(), scene.getHeight()));
    for (Node one = node; one != null; one = one.getParent()) {
      if (one.getClip() != null) {
        bounds = common(bounds, one.localToScene(one.getClip().getBoundsInParent()));
      }
    }
    return bounds;
  }

  private static Bounds common(Bounds a, Bounds b) {
    double x = Math.max(a.getMinX(), b.getMinX());
    double y = Math.max(a.getMinY(), b.getMinY());
    return new BoundingBox(
        x,
        y,
        Math.max(0, Math.min(a.getMaxX(), b.getMaxX()) - x),
        Math.max(0, Math.min(a.getMaxY(), b.getMaxY()) - y));
  }

  private static boolean isInSight(Node node) {
    Bounds bounds = visible(node);
    return bounds.getWidth() > 1 && bounds.getHeight() > 1;
  }

  /** Whether all of a node is in sight, but for a part of a pixel. */
  private static boolean isWhole(Node node) {
    Bounds all = node.localToScene(node.getLayoutBounds());
    Bounds seen = visible(node);
    return seen.getWidth() > all.getWidth() - 1 && seen.getHeight() > all.getHeight() - 1;
  }

  /** The type and the style classes: enough to find the node in the code. */
  private static String name(Node node) {
    Class<?> type = node.getClass();
    while (type.getSimpleName().isEmpty()) {
      type = type.getSuperclass();
    }
    return type.getSimpleName() + styles(node);
  }

  private static String styles(Node node) {
    return node.getStyleClass().stream()
        // Chosen by the user or by the entry, not by the page.
        .filter(style -> !style.startsWith("tint-"))
        .distinct()
        .sorted()
        .map(style -> "." + style)
        .collect(Collectors.joining());
  }

  /** The nearest node above that has a style class. */
  private static String place(Node node) {
    for (Node one = node.getParent(); one != null; one = one.getParent()) {
      if (!styles(one).isEmpty()) {
        return styles(one);
      }
    }
    return "";
  }

  // --- Names and roles ---------------------------------------------------------

  /** Looks at the names and roles of a page. Call it on the JavaFX Application Thread. */
  public void readNames(String page, Node root) {
    Set<Node> labelled =
        everything(root.getScene().getRoot())
            .filter(node -> node instanceof Label label && !isBlank(label.getText()))
            .map(node -> ((Label) node).getLabelFor())
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    for (Node node : nodes(root).filter(AccessibilityAudit::isInSight).toList()) {
      // The sidebar and the header are on every page: they are of the first one.
      if (!read.add(node)) {
        continue;
      }
      String at = page + " | " + name(node) + " in " + place(node) + " | ";
      boolean mouse = node.getOnMouseClicked() != null;
      boolean row = node.getAccessibleRole() == AccessibleRole.LIST_ITEM;
      boolean control =
          node.isFocusTraversable() && !(node instanceof ScrollPane)
              || node instanceof ButtonBase
              || node instanceof TextInputControl;
      if (row && isEmptyRow(node) || node.getStyleClass().contains("viewport")) {
        continue;
      }
      if ((control || mouse && !row) && NO_ROLE.contains(node.getAccessibleRole())) {
        names.add(at + "no role");
      }
      if ((control || mouse || row) && isBlank(spokenName(node)) && !labelled.contains(node)) {
        names.add(at + (hasPrompt(node) ? "no name but the prompt" : "no name"));
      }
      if (control && !node.isFocusTraversable()) {
        names.add(at + "never has the focus");
      }
      if (node instanceof TextInputControl field && !(node instanceof PasswordField)) {
        String text = field.getText();
        if (!isBlank(text)
            && !text.equals(node.queryAccessibleAttribute(AccessibleAttribute.TEXT))) {
          names.add(at + "the name is read in place of the value");
        }
      }
      // WCAG 2.2, 2.5.3; for a choice it is the value.
      if (control
          && node instanceof Labeled labeled
          && labeled.getContentDisplay() != ContentDisplay.GRAPHIC_ONLY
          && !isBlank(labeled.getText())
          && !(node.queryAccessibleAttribute(AccessibleAttribute.TEXT) instanceof String said
              && said.toLowerCase(Locale.ROOT)
                  .contains(labeled.getText().toLowerCase(Locale.ROOT)))) {
        names.add(at + "what it shows is not read");
      }
      if (isKey(node.getAccessibleText())
          || isKey(node.getAccessibleHelp())
          || node instanceof Labeled labeled && isKey(labeled.getText())) {
        names.add(at + "a key in place of a text");
      }
      if (node.getAccessibleRole() == AccessibleRole.LIST_VIEW) {
        readRows(at, node);
      }
    }
  }

  /**
   * Looks at the marks of what changed in a text: each has words, and something besides its colour.
   * Call it on the JavaFX Application Thread.
   */
  public void readMarks(String page, Node root) {
    Map<String, Set<String>> forms = new HashMap<>();
    for (Node node : everything(root).toList()) {
      String at = page + " | " + name(node) + " | ";
      List<String> styles = node.getStyleClass();
      if (styles.contains("change-mark") && node instanceof Region mark && isInSight(mark)) {
        if (isBlank(mark.getAccessibleText())) {
          names.add(at + "no words");
        }
        forms
            .computeIfAbsent(
                mark.getShape()
                    + " "
                    + (mark.getBackground() == null ? 0 : mark.getBackground().getFills().size()),
                _ -> new HashSet<>())
            .add(
                mark.getPseudoClassStates().stream()
                    .map(state -> state.getPseudoClassName())
                    .filter(List.of("added", "changed", "removed")::contains)
                    .collect(Collectors.joining()));
      } else if (styles.contains("change-removed")
          && node instanceof Text text
          && !text.isStrikethrough()) {
        names.add(at + "a mark that is a colour alone");
      } else if (styles.contains("change-added")
          && node instanceof Path tint
          && !tint.getElements().isEmpty()
          && !(root.lookup(".change-added-line") instanceof Path line
              && line.getStroke() != null
              && line.getElements().size() > 0)) {
        names.add(at + "a mark that is a colour alone");
      } else if (styles.contains("change-label")
          && isInSight(node)
          && isBlank(node.getAccessibleText())) {
        names.add(at + "no words");
      }
    }
    if (forms.values().stream().anyMatch(kinds -> kinds.size() > 1)) {
      names.add(page + " | .change-mark | a mark that is a colour alone");
    }
  }

  private void readRows(String at, Node list) {
    if (!(list.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT) instanceof Integer count)) {
      names.add(at + "does not tell the number of its rows");
    } else if (count > 0
        // Those that are scrolled away may have no node.
        && IntStream.range(0, count)
            .noneMatch(row ->
                list.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, row)
                    instanceof Node)) {
      names.add(at + "does not give its rows");
    }
  }

  /** The Tab key is a character here. Control-Tab leaves, and that must be said. */
  private void stays(String page, Node node) {
    if (!saysControlTab(node)) {
      keys.add(page + " | " + nameOf(node) + " | nothing says that Control-Tab leaves it");
    }
  }

  private static boolean saysControlTab(Node node) {
    String help = HeadlessFx.call(node::getAccessibleHelp);
    return help != null && help.contains("Control-Tab");
  }

  /** What a screen reader says of a node by itself. */
  private static String spokenName(Node node) {
    if (!isBlank(node.getAccessibleText())) {
      return node.getAccessibleText();
    }
    if (node instanceof Labeled labeled) {
      return labeled.getText();
    }
    // What it answers is its content.
    return node instanceof TextInputControl || node.getAccessibleRole() == AccessibleRole.TEXT_AREA
        ? ""
        : node.queryAccessibleAttribute(AccessibleAttribute.TEXT) instanceof String text
            ? text
            : "";
  }

  private static boolean hasPrompt(Node node) {
    return node instanceof TextInputControl field && !isBlank(field.getPromptText());
  }

  /** The lists of JavaFX fill their height with rows of nothing. */
  private static boolean isEmptyRow(Node node) {
    return node instanceof Cell<?> cell && cell.isEmpty();
  }

  private static boolean isBlank(String text) {
    return text == null || text.isBlank();
  }

  private static boolean isKey(String text) {
    return text != null && KEY.matcher(text).matches() && !FILE.matcher(text).matches();
  }

  // --- Larger text ---------------------------------------------------------------

  /**
   * Looks for texts that have no room. Titles of entries are left out: they are cut where the
   * window ends, at any size. So are the words of a version beside its mark on the line of time,
   * which are whole in the name of the mark, in its tooltip and below the line. Call it on the
   * JavaFX Application Thread.
   */
  public void readSizes(String page, Node root) {
    for (Node node : everything(root).filter(AccessibilityAudit::isInSight).toList()) {
      if (!(node instanceof Labeled labeled)
          || isBlank(labeled.getText())
          || labeled.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY
          || isInList(node)) {
        continue;
      }
      for (Node part : labeled.getChildrenUnmodifiable()) {
        if (part instanceof Text text
            && (!text.getText().replace("\n", " ").strip().equals(labeled.getText().strip())
                || text.getLayoutBounds().getHeight() > labeled.getHeight() + 1)) {
          sizes.add(page + " | " + name(node) + " in " + place(node) + " | is cut");
        }
      }
    }
  }

  /** What is in the list of entries: its rows, its titles and what it measures them with. */
  private static boolean isInList(Node node) {
    return Stream.iterate(node, one -> one != null, Node::getParent)
        .anyMatch(one ->
            one.getAccessibleRole() == AccessibleRole.LIST_ITEM
                || one.getStyleClass().contains("agenda-list")
                || one.getStyleClass().contains("version-words"));
  }

  // --- Contrast ----------------------------------------------------------------

  /** The pixels of a part of a scene. */
  private record Pixels(Rectangle2D part, int scale, int width, int height, int[] argb) {
    static Pixels of(Scene scene, Rectangle2D part, int scale) {
      SnapshotParameters how = new SnapshotParameters();
      how.setTransform(Transform.scale(scale, scale));
      how.setViewport(
          new Rectangle2D(
              part.getMinX() * scale,
              part.getMinY() * scale,
              part.getWidth() * scale,
              part.getHeight() * scale));
      WritableImage image = scene.getRoot().snapshot(how, null);
      int width = (int) image.getWidth();
      int height = (int) image.getHeight();
      int[] argb = new int[width * height];
      image
          .getPixelReader()
          .getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0, width);
      return new Pixels(part, scale, width, height, argb);
    }

    /** The colour at a place of the scene. */
    int at(double x, double y) {
      int column = (int) ((x - part.getMinX()) * scale);
      int row = (int) ((y - part.getMinY()) * scale);
      return argb[Math.clamp(row, 0, height - 1) * width + Math.clamp(column, 0, width - 1)];
    }

    /** How often each colour is in a part of the scene. */
    Map<Integer, Integer> colours(Bounds bounds) {
      Map<Integer, Integer> found = new HashMap<>();
      int right = Math.min(width, (int) ((bounds.getMaxX() - part.getMinX()) * scale));
      int bottom = Math.min(height, (int) ((bounds.getMaxY() - part.getMinY()) * scale));
      for (int y = Math.max(0, (int) ((bounds.getMinY() - part.getMinY()) * scale));
          y < bottom;
          y++) {
        for (int x = Math.max(0, (int) ((bounds.getMinX() - part.getMinX()) * scale));
            x < right;
            x++) {
          found.merge(argb[y * width + x], 1, Integer::sum);
        }
      }
      return found;
    }
  }

  private static double luminance(int argb) {
    return 0.2126 * linear(argb >> 16 & 0xff)
        + 0.7152 * linear(argb >> 8 & 0xff)
        + 0.0722 * linear(argb & 0xff);
  }

  private static double linear(int channel) {
    double value = channel / 255.0;
    return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
  }

  /** The ratio of WCAG, from 1 to 21. */
  public static double ratio(int one, int other) {
    double a = luminance(one);
    double b = luminance(other);
    return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
  }

  /**
   * Measures the texts and the frames of the controls of a page in both appearances, on what is
   * drawn. The scene must follow its colour scheme.
   */
  public void measure(String page, Scene scene, Supplier<Node> root) {
    try {
      for (ColorScheme scheme : List.of(ColorScheme.LIGHT, ColorScheme.DARK)) {
        HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
        HeadlessFx.awaitLayout(scene);
        texts = 0;
        HeadlessFx.run(() -> measure(scene, root.get(), scheme));
        if (texts == 0) {
          throw new AssertionError(page + " shows no text");
        }
      }
    } finally {
      HeadlessFx.run(() -> scene.getPreferences().setColorScheme(null));
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void measure(Scene scene, Node root, ColorScheme scheme) {
    Pixels pixels =
        Pixels.of(scene, new Rectangle2D(0, 0, scene.getWidth(), scene.getHeight()), SCALE);
    String in = scheme.name().toLowerCase(Locale.ROOT);
    for (Node node : everything(root).toList()) {
      // What cannot be used needs no contrast.
      if (node.isDisabled() || !isInSight(node)) {
        continue;
      }
      if (node instanceof Text text && !text.getText().isBlank() && isWhole(text)) {
        measureText(in, text, pixels);
      } else if (node instanceof Shape && node.getStyleClass().contains("icon-shape")) {
        measureIcon(in, node, pixels);
      } else if (hasFrame(node) && isWhole(node)) {
        measureFrame(in, node, pixels);
      }
    }
  }

  private void measureText(String scheme, Text text, Pixels pixels) {
    Map<Integer, Integer> colours = pixels.colours(text.localToScene(text.getLayoutBounds()));
    if (colours.isEmpty()) {
      return;
    }
    int back = colours.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    double drawn = colours.keySet().stream().mapToDouble(one -> ratio(one, back)).max().orElse(1);
    // Under something else, such as a title that stays in sight above the rows.
    if (drawn < 1.05) {
      return;
    }
    // A thin letter has no pixel of its whole colour: then the colour that it is given counts.
    texts++;
    double given = text.getFill() instanceof Color fill ? ratio(over(fill, text, back), back) : 1;
    double ratio = Math.max(drawn, given);
    double size = text.getFont().getSize();
    boolean bold = text.getFont().getStyle().toLowerCase(Locale.ROOT).contains("bold");
    if (ratio < (size >= 24 || bold && size >= 18.66 ? DRAWN : TEXT)) {
      note("text " + owner(text) + " | " + scheme, ratio);
    }
  }

  private void measureIcon(String scheme, Node icon, Pixels pixels) {
    Bounds bounds = icon.localToScene(icon.getLayoutBounds());
    Bounds around =
        new BoundingBox(
            bounds.getMinX() - 2,
            bounds.getMinY() - 2,
            bounds.getWidth() + 4,
            bounds.getHeight() + 4);
    Map<Integer, Integer> colours = pixels.colours(around);
    if (colours.isEmpty()) {
      return;
    }
    int back = colours.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    double drawn = colours.keySet().stream().mapToDouble(one -> ratio(one, back)).max().orElse(1);
    if (drawn > 1.05 && drawn < DRAWN) {
      note("icon in " + above(icon) + " | " + scheme, drawn);
    }
  }

  private static int over(Color fill, Node node, int back) {
    double opacity = fill.getOpacity();
    for (Node one = node; one != null; one = one.getParent()) {
      opacity *= one.getOpacity();
    }
    Color behind = Color.rgb(back >> 16 & 0xff, back >> 8 & 0xff, back & 0xff);
    Color seen =
        behind.interpolate(Color.color(fill.getRed(), fill.getGreen(), fill.getBlue()), opacity);
    return 0xff << 24
        | (int) Math.round(seen.getRed() * 255) << 16
        | (int) Math.round(seen.getGreen() * 255) << 8
        | (int) Math.round(seen.getBlue() * 255);
  }

  /** What gives a text its colour: its label, what that is in and the states of both. */
  private static String owner(Text text) {
    Node label =
        text.getParent() == null || !styles(text).equals(".text") ? text : text.getParent();
    return states(label) + " in " + above(label) + row(label);
  }

  /** Whether it is on a selected row, which has another colour. */
  private static String row(Node node) {
    for (Node one = node.getParent(); one != null; one = one.getParent()) {
      if (one.getStyleClass().contains("entry-row")) {
        return states(one).contains(":selected") ? " on a selected row" : "";
      }
    }
    return "";
  }

  private static String above(Node node) {
    for (Node one = node.getParent(); one != null; one = one.getParent()) {
      if (!styles(one).isEmpty()) {
        String tint =
            one.getStyleClass().stream()
                .filter(style -> style.startsWith("tint-"))
                .map(style -> "." + style)
                .collect(Collectors.joining());
        return states(one) + tint;
      }
    }
    return "";
  }

  private static String states(Node node) {
    return styles(node)
        + node.getPseudoClassStates().stream()
            .map(state -> state.getPseudoClassName())
            .filter(STATES::contains)
            .sorted()
            .map(state -> ":" + state)
            .collect(Collectors.joining());
  }

  private static boolean hasFrame(Node node) {
    return node instanceof ButtonBase && !(node instanceof Hyperlink)
        || node instanceof TextInputControl
        || node instanceof ComboBoxBase<?>;
  }

  /** The best contrast of the frame or of the surface of a control to what is around it. */
  private void measureFrame(String scheme, Node node, Pixels pixels) {
    Node box = node instanceof CheckBox && node.lookup(".box") != null ? node.lookup(".box") : node;
    Bounds bounds = box.localToScene(box.getLayoutBounds());
    double y = bounds.getCenterY();
    int around = pixels.at(bounds.getMinX() - 2.5, y);
    double best = 1;
    for (double x = -0.5; x < 4; x += 1.0 / SCALE) {
      best = Math.max(best, ratio(pixels.at(bounds.getMinX() + x, y), around));
    }
    // Without a frame, its text or its icon is what is seen.
    if (best < DRAWN && best > 1.02) {
      note("frame " + states(node) + " in " + place(node) + " | " + scheme, best);
    }
  }

  private void note(String what, double ratio) {
    ratios.merge(what, ratio, Math::min);
  }

  // --- Keyboard ------------------------------------------------------------------

  private record Stop(Node node, String name, Rectangle2D part, Map<ColorScheme, Pixels> focused) {}

  /**
   * Goes round a page with the Tab key and lists what the key does not reach, where the focus is
   * lost or caught, and what does not show that it has the focus. The focus must be in the page.
   */
  public void walk(String page, Scene scene, Supplier<Node> root) {
    Set<Node> reached = Collections.newSetFromMap(new IdentityHashMap<>());
    List<Node> wanted =
        HeadlessFx.call(() ->
            nodes(root.get())
                .filter(node ->
                    node.isFocusTraversable()
                        && !node.isDisabled()
                        && !(node instanceof ScrollPane)
                        && isInSight(node))
                .toList());
    Map<Node, String> called =
        HeadlessFx.call(() -> {
          Map<Node, String> all = new IdentityHashMap<>();
          wanted.forEach(node -> all.put(node, name(node) + " in " + place(node)));
          return all;
        });
    List<Stop> before = new ArrayList<>();
    // Each step but the last one reaches a node for the first time.
    long most = HeadlessFx.call(() -> stops(scene.getRoot())) + 1;
    for (long i = 0; ; i++) {
      if (i == most) {
        keys.add(page + " | the Tab key does not come round");
        break;
      }
      Node from = HeadlessFx.call(scene::getFocusOwner);
      if (from != null && from.getStyleClass().contains("org-editor")) {
        stays(page, from);
        leaveText();
      } else {
        HeadlessFx.type(KeyCode.TAB);
      }
      HeadlessFx.awaitLayout(scene);
      Node now = HeadlessFx.call(scene::getFocusOwner);
      if (now == null) {
        keys.add(page + " | " + "the focus is lost after " + nameOf(from));
        return;
      }
      if (now == from && now instanceof TextArea area) {
        stays(page, now);
        HeadlessFx.run(area::undo);
        leaveText();
        HeadlessFx.awaitLayout(scene);
        now = HeadlessFx.call(scene::getFocusOwner);
      } else if (now == from && saysControlTab(now)) {
        // The Tab key walks the parts of the control first.
        leaveText();
        HeadlessFx.awaitLayout(scene);
        now = HeadlessFx.call(scene::getFocusOwner);
      }
      if (now == from) {
        if (wanted.size() > 1) {
          keys.add(page + " | " + nameOf(now) + " | the Tab key does not leave it");
        }
        reached.add(now);
        break;
      }
      before.forEach(stop -> compare(scene, stop));
      before.clear();
      if (!reached.add(now)) {
        break;
      }
      focused(scene, now).ifPresent(before::add);
    }
    for (Node node : wanted) {
      if (!reached.contains(node)) {
        keys.add(page + " | " + called.get(node) + " | not reached by the Tab key");
      }
    }
  }

  /** Counts what can have the focus, in sight or not: it may be scrolled to or shown meanwhile. */
  private static long stops(Node node) {
    return (node.isFocusTraversable() ? 1 : 0)
        + (node instanceof Parent parent
            ? parent.getChildrenUnmodifiable().stream().mapToLong(AccessibilityAudit::stops).sum()
            : 0);
  }

  private static void leaveText() {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.CONTROL);
      robot.keyType(KeyCode.TAB);
      robot.keyRelease(KeyCode.CONTROL);
    });
  }

  private static String nameOf(Node node) {
    return HeadlessFx.call(() -> node == null ? "nothing" : name(node) + " in " + place(node));
  }

  /** Draws a control that has the focus, in both appearances; empty if it was drawn before. */
  private Optional<Stop> focused(Scene scene, Node node) {
    Optional<Stop> stop =
        HeadlessFx.call(() -> {
          String name = name(node) + " in " + place(node);
          if (!isInSight(node) || !ringed.add(name)) {
            return Optional.empty();
          }
          Bounds seen = visible(node);
          double x = Math.max(0, Math.floor(seen.getMinX()) - 3);
          double y = Math.max(0, Math.floor(seen.getMinY()) - 3);
          Rectangle2D part =
              new Rectangle2D(
                  x,
                  y,
                  Math.min(scene.getWidth(), Math.ceil(seen.getMaxX()) + 3) - x,
                  Math.min(scene.getHeight(), Math.ceil(seen.getMaxY()) + 3) - y);
          return Optional.of(new Stop(node, name, part, new EnumMap<>(ColorScheme.class)));
        });
    stop.ifPresent(one -> one.focused().putAll(draw(scene, one.part())));
    return stop;
  }

  private static Map<ColorScheme, Pixels> draw(Scene scene, Rectangle2D part) {
    Map<ColorScheme, Pixels> drawn = new EnumMap<>(ColorScheme.class);
    for (ColorScheme scheme : List.of(ColorScheme.DARK, ColorScheme.LIGHT)) {
      HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
      HeadlessFx.awaitLayout(scene);
      drawn.put(scheme, HeadlessFx.call(() -> Pixels.of(scene, part, 1)));
    }
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(null));
    return drawn;
  }

  /** WCAG 2.2, 2.4.13: what the focus changes must differ enough from what was there. */
  private void compare(Scene scene, Stop stop) {
    if (HeadlessFx.call(() -> stop.node().getScene() != scene)) {
      return;
    }
    draw(scene, stop.part())
        .forEach((scheme, without) -> {
          int[] with = stop.focused().get(scheme).argb();
          double[] changed = new double[with.length];
          for (int i = 0; i < changed.length; i++) {
            changed[i] = ratio(without.argb()[i], with[i]);
          }
          Arrays.sort(changed);
          int least =
              stop.node().getStyleClass().contains("org-editor") ? CARET_PIXELS : RING_PIXELS;
          double ring = changed[Math.max(0, changed.length - least)];
          if (ring < DRAWN) {
            note("focus " + stop.name() + " | " + scheme.name().toLowerCase(Locale.ROOT), ring);
          }
        });
  }
}
