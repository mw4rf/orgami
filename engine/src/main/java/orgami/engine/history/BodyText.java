package orgami.engine.history;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.logbook.LogNote;
import orgami.orgcore.logbook.LogRecord;
import orgami.orgcore.logbook.Logbook;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PropertyDrawer;

/**
 * The lines of a body, without their terminators: those that the user writes, and apart from them
 * those in which Org records what happened (changes of state and of dates, notes, clocks), in a
 * drawer or not. The property drawer of the file is in neither.
 */
record BodyText(List<String> lines, List<String> log) {
  /** How the notes begin that Org writes in the text when there is no drawer for them. */
  private static final List<String> NOTES = List.of("Note taken on", "CLOSING NOTE", "Refiled on");

  static BodyText of(SourceText source, Optional<? extends Container> section) {
    if (section.isEmpty()) {
      return new BodyText(List.of(), List.of());
    }
    StringBuilder lines = new StringBuilder();
    StringBuilder log = new StringBuilder();
    int at = section.get().span().start();
    for (Cut cut : cuts(source, section.get())) {
      lines.append(source.text(), at, cut.span().start());
      if (cut.log()) {
        log.append(source.text(), cut.span().start(), cut.span().end());
      }
      at = cut.span().end();
    }
    lines.append(source.text(), at, section.get().span().end());
    return new BodyText(lines.toString().lines().toList(), log.toString().lines().toList());
  }

  /** A part that is not text of the user. */
  private record Cut(Span span, boolean log) {}

  /** Returns the parts that are not text of the user, in text order. */
  private static List<Cut> cuts(SourceText source, Container section) {
    List<Cut> found = new ArrayList<>();
    for (Node child : section.children()) {
      switch (child) {
        case Clock clock -> found.add(new Cut(clock.span(), true));
        case PropertyDrawer drawer -> found.add(new Cut(drawer.span(), false));
        case Drawer drawer when isLog(source, drawer) -> found.add(new Cut(drawer.span(), true));
        case PlainList list ->
            list.items().stream()
                .filter(item -> isRecord(source, item))
                .forEach(item -> found.add(new Cut(item.span(), true)));
        default -> {}
      }
    }
    return found;
  }

  /** The name of the drawer is a setting, so what is in it counts too. */
  private static boolean isLog(SourceText source, Drawer drawer) {
    if (drawer.name().filter(name -> source.text(name).equalsIgnoreCase("LOGBOOK")).isPresent()) {
      return true;
    }
    List<Element> elements =
        drawer.elements().stream().filter(element -> !(element instanceof BlankLines)).toList();
    return !elements.isEmpty()
        && elements.stream()
            .allMatch(element ->
                element instanceof Clock
                    || element instanceof PlainList list
                        && list.items().stream()
                            .allMatch(item -> Logbook.record(source, item).isPresent()));
  }

  private static boolean isRecord(SourceText source, ListItem item) {
    Optional<LogRecord> record = Logbook.record(source, item);
    return record.isPresent()
        && (!(record.get() instanceof LogNote note)
            || note.label().filter(label -> NOTES.contains(source.text(label))).isPresent());
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "BodyText[lines=" + lines.size() + ", log=" + log.size() + "]";
  }
}
