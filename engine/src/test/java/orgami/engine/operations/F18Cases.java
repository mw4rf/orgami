package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import orgami.engine.operations.CaseForm.Symbol;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/** F18: {@link ToggleCheckbox}. */
final class F18Cases implements FeatureCases {
  /** At {@code nil}, items of every level count; at {@code t}, which is the default, one level. */
  private static final String HIERARCHICAL = "org-checkbox-hierarchical-statistics";

  /**
   * A line around a block, or an item without text, which a carriage return at the end of the line
   * hides, as it hides a drawer; the result of Emacs on the case is then no example.
   */
  private static final Set<String> HIDDEN_BY_CARRIAGE_RETURNS =
      Set.of(
          "checkbox-add-box-empty-item",
          "checkbox-cookie-in-block",
          "checkbox-cookie-of-item-before-block",
          "checkbox-cookie-of-item-with-block",
          "checkbox-in-item-block");

  @Override
  public String feature() {
    return "F18";
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "org-toggle-checkbox",
        (step, files) -> {
          Object hierarchical = files.one().variables().getOrDefault(HIERARCHICAL, new Symbol("t"));
          return List.of(
              new FileChange(
                  step.file(),
                  files.entry(),
                  toggle(
                      step, files.file(), files.entry(), hierarchical.equals(new Symbol("nil")))));
        });
  }

  @Override
  public Set<String> variables() {
    return Set.of(HIERARCHICAL);
  }

  /** {@code ToggleCheckboxTest} says what becomes of such texts. */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return variant != Variant.MIXED_CARRIAGE_RETURNS
        || !HIDDEN_BY_CARRIAGE_RETURNS.contains(one.name());
  }

  private static Operation toggle(Step step, OrgFile file, int entry, boolean everyLevel) {
    ToggleCheckbox.Change change =
        switch (step.prefix().map(Object::toString).orElse("")) {
          case "" -> ToggleCheckbox.Change.TOGGLE;
          case "[4]" -> ToggleCheckbox.Change.PRESENCE;
          case "[16]" -> ToggleCheckbox.Change.PARTIAL;
          case String other -> throw new IllegalArgumentException(other);
        };
    Part part = part(file, entry);
    // Without a place the cursor is at the start.
    String cursor = step.at().orElse("|");
    String text = part.source().text(part.span()).replace("\r", "");
    int found = text.indexOf(cursor.replace("|", ""));
    if (found < 0) {
      throw new AssertionError("no such place in the entry");
    }
    int at = found + cursor.indexOf('|');
    int line = (int) text.substring(0, at).chars().filter(c -> c == '\n').count();
    return new ToggleCheckbox(place(part, line), change, everyLevel);
  }

  private static Part part(OrgFile file, int entry) {
    return entry < 0 ? Part.beforeFirstHeadline(file.document()) : Part.of(file.document(), entry);
  }

  private static ItemPlace place(Part part, int line) {
    return new ItemPlace(part.entry().isEmpty(), line, part.line(part.firstLine() + line));
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, file, entry) -> {
      Part part = part(file, random.nextInt(8) == 0 ? -1 : entry);
      return new ToggleCheckbox(
          random.nextInt(20) == 0
              ? new ItemPlace(random.nextBoolean(), random.nextInt(9), "- [ ] item")
              : anyPlace(random, part),
          ToggleCheckbox.Change.values()[Math.max(0, random.nextInt(6) - 3)],
          random.nextInt(8) == 0);
    });
  }

  /** Mostly an item, if there is one. */
  private static ItemPlace anyPlace(Random random, Part part) {
    int lines = part.endLine() - part.firstLine();
    if (lines == 0) {
      return new ItemPlace(part.entry().isEmpty(), 0, "");
    }
    List<Integer> items = new ArrayList<>();
    for (int line = 0; line < lines; line++) {
      if (part.line(part.firstLine() + line).matches("[ \t]*[-+] .*")) {
        items.add(line);
      }
    }
    return place(
        part,
        items.isEmpty() || random.nextInt(8) == 0
            ? random.nextInt(lines)
            : items.get(random.nextInt(items.size())));
  }
}
