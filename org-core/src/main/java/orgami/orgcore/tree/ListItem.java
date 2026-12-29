package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * An item: its bullet, its counter, its checkbox and its term, then what they introduce. The text
 * on the line of the bullet is a paragraph that starts inside the line.
 */
public record ListItem(Span span, List<Node> children) implements Container {
  public ListItem {
    children = List.copyOf(children);
  }

  /** Returns the bullet: {@code -}, {@code +}, {@code *}, {@code 1.} or {@code 1)}. */
  public Span bullet() {
    return token(TokenKind.BULLET).orElseThrow();
  }

  /** Returns whether the bullet is a number. */
  public boolean ordered(SourceText source) {
    char last = source.charAt(bullet().end() - 1);
    return last == '.' || last == ')';
  }

  /** Returns the counter that sets the number of the item, {@code [@5]}. */
  public Optional<Span> counter() {
    return token(TokenKind.COUNTER);
  }

  /** Returns the checkbox, brackets included. */
  public Optional<Span> checkbox() {
    return token(TokenKind.CHECKBOX);
  }

  /** Returns the state of the checkbox, if there is one. */
  public Optional<CheckboxState> checkboxState(SourceText source) {
    return checkbox()
        .map(box ->
            switch (source.charAt(box.start() + 1)) {
              case ' ' -> CheckboxState.EMPTY;
              case 'X' -> CheckboxState.CHECKED;
              default -> CheckboxState.PARTIAL;
            });
  }

  /** Returns the term of a description item, the text before {@code ::}. */
  public Optional<Span> term() {
    return token(TokenKind.TERM);
  }

  /** Returns the elements of the item, nested lists included. */
  public List<Element> elements() {
    return Enclosed.elements(children);
  }

  /** Returns the span of the elements: from after the bullet and what goes with it to the end. */
  public Span contents() {
    List<Element> elements = elements();
    int start = elements.isEmpty() ? span.end() : elements.getFirst().span().start();
    return new Span(start, span.end());
  }
}
