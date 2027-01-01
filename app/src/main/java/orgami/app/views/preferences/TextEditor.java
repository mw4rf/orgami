package orgami.app.views.preferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Control;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import orgami.app.controls.SpokenArea;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;

/**
 * A field where the value is written as text. The text is taken when the field is left, and with
 * the return key where it does not write a line. What is no number is given as a text, so that the
 * reader of the file says what it expects. An address is a secret: it is whole only while the
 * keyboard is in its field.
 */
final class TextEditor extends FieldEditor {
  /**
   * How a value is written in the field.
   *
   * @param canShow whether the field can show a value and give it back as it was
   */
  private record Notation(
      Function<Object, String> text,
      Function<String, Object> value,
      Function<Object, Boolean> canShow) {}

  private static final int MOST_ROWS = 8;

  /** An area that does not show all its lines; the others need no scroll bar. */
  private static final PseudoClass LONG = PseudoClass.getPseudoClass("long");

  /** What the stylesheet leaves around the text of an area, with room to spare for its caret. */
  private static final double PADDING_X = 20;

  private static final double PADDING_Y = 12;

  private final TextInputControl control;
  private final Notation notation;
  private final int minRows;

  /** What the control has in place of a secret while the keyboard is elsewhere. */
  private final Optional<UnaryOperator<String>> mask;

  /** The text of the value that was shown last. */
  private String shown = "";

  /** The text that the mask stands for, while it does. */
  private Optional<String> behind;

  private TextEditor(TextInputControl control, Notation notation, int minRows) {
    this(control, notation, minRows, Optional.empty());
  }

  private TextEditor(
      TextInputControl control,
      Notation notation,
      int minRows,
      Optional<UnaryOperator<String>> mask) {
    this.control = control;
    this.notation = notation;
    this.minRows = minRows;
    this.mask = mask;
    this.behind = mask.map(_ -> "");
    control
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (focused) {
            unveil();
          } else {
            veil();
            take();
          }
        });
    if (control instanceof TextArea area) {
      area.setWrapText(true);
      area.setMinHeight(Region.USE_PREF_SIZE);
      Stream.of(area.textProperty(), area.fontProperty(), area.widthProperty())
          .forEach(property -> property.addListener((_, _, _) -> fit(area)));
      fit(area);
      area.addEventFilter(
          KeyEvent.KEY_PRESSED,
          event -> {
            if (event.getCode() == KeyCode.TAB && !event.isShortcutDown() && !event.isAltDown()) {
              area.requestFocusTraversal(
                  event.isShiftDown() ? TraversalDirection.PREVIOUS : TraversalDirection.NEXT);
              event.consume();
            }
          });
    } else if (control instanceof TextField field) {
      field.setOnAction(_ -> take());
    }
  }

  static TextEditor of(Field.Kind kind, Messages messages) {
    return switch (kind) {
      case Field.Whole _ -> number(field(Object::toString, text -> whole(text.strip())));
      case Field.Decimal _ ->
          number(
              field(
                  value ->
                      messages.decimal(
                          value.toString().endsWith(".0")
                              ? value.toString().replace(".0", "")
                              : value.toString()),
                  text -> decimal(text.strip().replace(',', '.'))));
      case Field.Text _ -> field(Object::toString, text -> text);
      case Field.Address _ ->
          new TextEditor(
              new SpokenField(),
              new Notation(Object::toString, String::strip, value -> !has(value, "\n", "\r")),
              1,
              Optional.of(SecretAddress::masked));
      case Field.Body _ ->
          area(3, new Notation(Object::toString, text -> text, value -> !has(value, "\r")));
      case Field.Words _ ->
          area(
              1,
              new Notation(
                  value -> joined(value, " "),
                  text -> Stream.of(text.split("\\s+")).filter(word -> !word.isEmpty()).toList(),
                  value -> !has(value, " ", "\n", "\t")));
      case Field.Lines _ ->
          area(
              2,
              new Notation(
                  value -> joined(value, "\n"),
                  text -> text.lines().filter(line -> !line.isBlank()).toList(),
                  value -> !has(value, "\n", "\r")));
      case Field.Pairs _ ->
          area(
              2,
              new Notation(
                  value ->
                      ((Map<?, ?>) value)
                          .entrySet().stream()
                              .map(entry -> entry.getKey() + " " + entry.getValue())
                              .collect(Collectors.joining("\n")),
                  TextEditor::pairs,
                  value -> !has(List.copyOf(((Map<?, ?>) value).values()), "\n", "\r")));
      default -> throw new IllegalArgumentException("not written as text: " + kind);
    };
  }

  /** A number needs no more room than its digits; the stylesheet gives it. */
  private static TextEditor number(TextEditor editor) {
    editor.control.getStyleClass().add("number-field");
    return editor;
  }

  static TextEditor field(Function<Object, String> text, Function<String, Object> value) {
    return new TextEditor(
        new SpokenField(), new Notation(text, value, shown -> !has(shown, "\n", "\r")), 1);
  }

  private static TextEditor area(int minRows, Notation notation) {
    return new TextEditor(new SpokenArea(), notation, minRows);
  }

  private static String joined(Object list, String separator) {
    return ((List<?>) list).stream().map(Object::toString).collect(Collectors.joining(separator));
  }

  /** Whether a text, or an item of a list, holds one of some texts. */
  private static boolean has(Object value, String... parts) {
    List<?> texts = value instanceof List<?> list ? list : List.of(value);
    return texts.stream()
        .anyMatch(text -> Stream.of(parts).anyMatch(part -> text.toString().contains(part)));
  }

  private static Object whole(String text) {
    try {
      return Long.valueOf(text);
    } catch (NumberFormatException e) {
      return text;
    }
  }

  private static Object decimal(String text) {
    try {
      double number = Double.parseDouble(text);
      return Double.isFinite(number) ? number : text;
    } catch (NumberFormatException e) {
      return text;
    }
  }

  private static Map<String, String> pairs(String text) {
    Map<String, String> pairs = new LinkedHashMap<>();
    for (String line : text.lines().filter(line -> !line.isBlank()).toList()) {
      String pair = line.stripLeading();
      int space = pair.indexOf(' ');
      pairs.put(
          space < 0 ? pair : pair.substring(0, space), space < 0 ? "" : pair.substring(space + 1));
    }
    return pairs;
  }

  @Override
  Node node() {
    return control;
  }

  @Override
  Control control() {
    return control;
  }

  TextInputControl input() {
    return control;
  }

  @Override
  void show(Object value) {
    String text = notation.text().apply(value);
    boolean writing = control.isFocused() && !isUnchanged();
    if (!writing && !written().equals(text)) {
      if (behind.isPresent()) {
        hide(text);
      } else {
        control.setText(text);
      }
    }
    shown = text;
    control.setEditable(notation.canShow().apply(value));
  }

  /** Whether what is written stands for the value that the file has. */
  boolean isUnchanged() {
    return written().equals(shown);
  }

  /** Returns the text that the user has written, whether or not the control shows it. */
  private String written() {
    return behind.orElseGet(control::getText);
  }

  private void hide(String text) {
    behind = Optional.of(text);
    control.setText(mask.orElseThrow().apply(text));
  }

  private void veil() {
    if (mask.isPresent() && behind.isEmpty()) {
      hide(control.getText());
    }
  }

  private void unveil() {
    behind.ifPresent(text -> {
      behind = Optional.empty();
      control.setText(text);
    });
  }

  /** Takes the text as the value, unless it is the one that was shown. */
  private void take() {
    if (control.isEditable()) {
      commit(isUnchanged() ? null : notation.value().apply(written()));
    }
  }

  /** Gives an area the height of its lines as they are wrapped, up to a limit. */
  private void fit(TextArea area) {
    double line = height("", area);
    double text = area.getWidth() > PADDING_X ? height(area.getText(), area) : line;
    area.pseudoClassStateChanged(LONG, text > line * MOST_ROWS);
    area.setPrefHeight(Math.clamp(text, line * minRows, line * MOST_ROWS) + PADDING_Y);
  }

  private static double height(String content, TextArea area) {
    Text text = new Text(content);
    text.setFont(area.getFont());
    text.setWrappingWidth(Math.max(1, area.getWidth() - PADDING_X));
    return Math.ceil(text.getLayoutBounds().getHeight());
  }
}
