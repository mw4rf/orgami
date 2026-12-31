package orgami.app.editor.org;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.org.OrgText.Fold;
import orgami.app.editor.org.OrgText.Update;
import orgami.app.editor.text.TextDocument;

/** Folds the drawers, the blocks and the subtrees of an editor. */
final class OrgFolds {
  private final EditorControl editor;
  private final TextDocument document;
  private final OrgText text;

  OrgFolds(EditorControl editor, OrgText text) {
    this.editor = editor;
    this.document = editor.document();
    this.text = text;
  }

  /** Folds the drawers of a text that was just loaded, its blocks, or both. */
  void foldAtLoad(boolean drawers, boolean blocks) {
    foldAll(text.folds(drawers, blocks));
  }

  /** Leaves in sight the headlines down to a level. */
  void overview(int deepest) {
    foldAll(text.overview(deepest));
  }

  /** Folds what lines have below them, where a change has opened it. */
  void again(List<Integer> headers) {
    headers.stream().filter(header -> !isFolded(header)).forEach(this::fold);
  }

  /** Folds what lines have below them if it is the same as before, and opens it otherwise. */
  void again(Map<Integer, List<String>> hidden) {
    hidden.forEach((header, before) -> {
      if (!before.equals(below(header))) {
        editor.unfold(header);
      } else if (!isFolded(header)) {
        fold(header);
      }
    });
  }

  private List<String> below(int header) {
    int last = text.lastOfFold(header).orElse(header);
    return IntStream.rangeClosed(header + 1, last).mapToObj(document::line).toList();
  }

  private void foldAll(List<Fold> folds) {
    // The document first, which costs nothing, then the control once, for the caret and the view.
    folds.forEach(fold -> document.fold(fold.first(), fold.last()));
    if (!folds.isEmpty()) {
      editor.fold(folds.getFirst().first(), folds.getFirst().last());
    }
  }

  /**
   * Opens the folds that no longer hide what their line has below it: the end of the drawer is
   * gone, or lines came into the subtree. Folding them too would hide what is being written.
   */
  void follow(Update update) {
    for (int header : document.foldHeaders()) {
      boolean touched = header >= update.first() && header < update.end();
      if ((touched || (update.reshaped() && text.isHeadline(header)))
          && !document.foldOf(header).equals(text.lastOfFold(header))) {
        editor.unfold(header);
      }
    }
  }

  private boolean isFolded(int line) {
    return document.foldOf(line).isPresent();
  }

  private void fold(int line) {
    text.lastOfFold(line).ifPresent(last -> editor.fold(line, last));
  }

  /**
   * Opens or folds what a line has below it. A headline goes, as in Org, from folded to its text
   * with its children folded, then to all of its subtree, then back.
   *
   * @return false if the line is neither a headline nor the first one of a drawer or a block
   */
  boolean cycle(int line) {
    boolean headline = text.isHeadline(line);
    if (text.lastOfFold(line).isEmpty()) {
      return headline;
    }
    List<Integer> children =
        headline
            ? text.children(line).stream()
                .filter(child -> text.lastOfFold(child).isPresent())
                .toList()
            : List.of();
    if (isFolded(line)) {
      editor.unfold(line);
      children.forEach(this::fold);
    } else if (!children.isEmpty() && children.stream().allMatch(this::isFolded)) {
      int last = text.lastOfFold(line).getAsInt();
      document.foldHeaders().stream()
          .filter(header -> header > line && header <= last && text.isHeadline(header))
          .forEach(editor::unfold);
    } else {
      fold(line);
    }
    return true;
  }

  /**
   * What Tab does: {@link #cycle}, and elsewhere what it did before.
   *
   * @param otherwise the action that the key had
   * @param whileSelected whether to fold also when something is selected
   */
  record Cycle(OrgFolds folds, Optional<EditorAction> otherwise, BooleanSupplier whileSelected)
      implements EditorAction {
    @Override
    public String id() {
      return "cycle-fold";
    }

    @Override
    public boolean perform(EditorControl editor) {
      if ((editor.selection().isEmpty() || whileSelected.getAsBoolean())
          && folds.cycle(editor.selection().caret().line())) {
        return true;
      }
      return otherwise.map(action -> action.perform(editor)).orElse(false);
    }
  }
}
