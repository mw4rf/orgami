package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.store.GateTarget.Extent;

/**
 * Right plans on generated documents always pass, and so do their inverse and their composition; a
 * right plan with one thing made wrong never does. Failures show the seed.
 */
class GatePropertyTest {
  private static final int SEEDS = 4_000;
  private static final GateTarget WHOLE = new GateTarget.WholeFile();
  private static final Gate GATE = new Gate(Change.LIMIT);

  /**
   * A document with look-alikes: delimiters without other half, headlines in blocks, same titles.
   */
  private static Document document(Random random) {
    String[] lines = {
      "* TODO a",
      "* a",
      "** [#B] b :x:y:",
      "*** COMMENT c",
      "** DONE a :é:",
      "* ",
      "SCHEDULED: <2026-01-05 Mon>",
      ":PROPERTIES:\n:ID: 1\n:END:",
      ":LOGBOOK:\n- x\n:END:",
      ":LOGBOOK:",
      ":END:",
      "#+begin_src x\n:END:\n#+end_src",
      "#+begin_example",
      "#+TODO: A | B",
      "- item\n  text",
      "text",
      "\uD83D\uDE00 é",
      ""
    };
    StringBuilder text = new StringBuilder(random.nextInt(8) == 0 ? "\uFEFF" : "");
    for (int i = random.nextInt(12); i > 0; i--) {
      text.append(lines[random.nextInt(lines.length)]).append('\n');
    }
    if (random.nextInt(4) == 0 && text.toString().endsWith("\n")) {
      text.setLength(text.length() - 1);
    }
    String result = text.toString();
    return Change.parse(random.nextInt(4) == 0 ? result.replace("\n", "\r\n") : result);
  }

  private static String newline(Document document) {
    return document.source().lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
  }

  /** Collects what an operation does, and completes the last line of the file. */
  private static final class Builder {
    private final Document before;
    private final String newline;
    private final List<TextEdit> edits = new ArrayList<>();
    private final List<Region> regions = new ArrayList<>();
    private final List<EntryChange> changes = new ArrayList<>();
    private Optional<BodyOutline> zeroth = Optional.empty();

    private Builder(Document before) {
      this.before = before;
      this.newline = newline(before);
    }

    private Entry entry(int index) {
      return before.allEntries().get(index);
    }

    private EntryOutline outline(int index) {
      return DocumentOutline.of(before).entries().get(index);
    }

    private void insertLines(int entry, int at, String lines) {
      edits.add(TextEdit.insert(at, lines.replace("\n", newline)));
      regions.add(Region.lines(entry, new Span(at, at)));
    }

    private EditPlan plan() {
      int length = before.source().length();
      boolean complete = FinalNewline.between(before.text(), "") == FinalNewline.KEPT;
      boolean endRemoved =
          edits.stream()
              .anyMatch(e -> e.start() < e.end() && e.end() == length && e.replacement().isEmpty());
      if (!complete && !endRemoved) {
        int place = (int) edits.stream().filter(edit -> edit.start() < length).count();
        edits.add(place, TextEdit.insert(length, newline));
        regions.add(Region.endOfFile(length));
      }
      return new EditPlan(
          edits,
          regions,
          new StructuralDelta(zeroth, changes, complete ? FinalNewline.KEPT : FinalNewline.ADDED));
    }
  }

  /** A plan and the target it is for. */
  private record Operation(EditPlan plan, GateTarget target) {}

  private static Optional<Operation> operation(Random random, Document before) {
    Builder builder = new Builder(before);
    int count = before.allEntries().size();
    if (count == 0 || random.nextInt(12) == 0) {
      int end = OwnSpans.of(before).zerothSection().end();
      builder.edits.add(TextEdit.insert(end, "zz" + builder.newline));
      builder.regions.addAll(Region.covering(OwnSpans.of(before), new Span(end, end)));
      builder.zeroth = Optional.of(DocumentOutline.of(before).zerothSection());
      return Optional.of(new Operation(builder.plan(), WHOLE));
    }
    int entry = random.nextInt(count);
    Extent extent = Extent.ENTRY;
    switch (random.nextInt(6)) {
      case 0 -> {
        Span title = builder.entry(entry).headline().title().orElse(null);
        if (title == null || before.source().text(title).equals("new title")) {
          return Optional.empty();
        }
        builder.edits.add(TextEdit.replace(title, "new title"));
        builder.regions.add(Region.withinLine(entry, title));
        builder.changes.add(new Modified(entry, builder.outline(entry).withTitle("new title")));
      }
      case 1 -> {
        if (builder.entry(entry).planning().isPresent()) {
          return Optional.empty();
        }
        String line = "DEADLINE: <2026-02-03 Tue>\n";
        builder.insertLines(entry, builder.entry(entry).headline().span().end(), line);
        builder.changes.add(
            new Modified(
                entry,
                builder
                    .outline(entry)
                    .withPlanning(Change.outline("* a\n" + line).entries().getFirst().planning())));
      }
      case 2 -> {
        Entry one = builder.entry(entry);
        int at =
            one.propertyDrawer()
                .map(drawer -> drawer.span().end())
                .or(() -> one.planning().map(line -> line.span().end()))
                .orElse(one.headline().span().end());
        builder.insertLines(entry, at, ":NOTES:\n- a note\n:END:\n");
        EntryOutline outline = builder.outline(entry);
        List<String> drawers = new ArrayList<>(outline.body().drawers());
        drawers.addFirst("NOTES");
        builder.changes.add(
            new Modified(entry, outline.withBody(outline.body().withDrawers(drawers))));
      }
      case 3 -> {
        extent = Extent.SUBTREE;
        Span span = builder.entry(entry).span();
        builder.edits.add(TextEdit.delete(span));
        builder.regions.addAll(Region.covering(OwnSpans.of(before), span));
        for (int i = entry; i < count && builder.entry(i).span().start() < span.end(); i++) {
          builder.changes.add(new Removed(i));
        }
      }
      case 4 -> {
        int at = builder.entry(entry).ownSpan().end();
        String headline = "*".repeat(builder.entry(entry).level() + 1) + " added :t:\n";
        builder.insertLines(entry, at, headline);
        builder.changes.add(new Added(entry + 1, Change.outline(headline).entries().getFirst()));
      }
      default -> {
        Optional<Property> none = builder.outline(entry).body().properties().stream().findFirst();
        if (none.isPresent()) {
          Span drawer = builder.entry(entry).propertyDrawer().orElseThrow().contents();
          builder.insertLines(entry, drawer.end(), ":NEW: v\n");
        } else {
          int at =
              builder
                  .entry(entry)
                  .planning()
                  .map(line -> line.span().end())
                  .orElse(builder.entry(entry).headline().span().end());
          builder.insertLines(entry, at, ":PROPERTIES:\n:NEW: v\n:END:\n");
        }
        EntryOutline outline = builder.outline(entry);
        List<Property> properties = new ArrayList<>(outline.body().properties());
        properties.add(new Property("NEW", "v"));
        builder.changes.add(
            new Modified(entry, outline.withBody(outline.body().withProperties(properties))));
      }
    }
    return Optional.of(new Operation(builder.plan(), target(before, entry, extent)));
  }

  /** Entries with the same titles, parents included, and the same text cannot be told apart. */
  private static GateTarget target(Document before, int entry, Extent extent) {
    GateTarget.Located located = Change.byContent(before, entry, extent);
    long same =
        IntStream.range(0, before.allEntries().size())
            .filter(
                i -> Change.byContent(before, i, extent).reference().equals(located.reference()))
            .count();
    return same == 1 ? located : WHOLE;
  }

  private static GateVerdict check(
      Document before, EditPlan plan, SourceText after, GateTarget target) {
    return GATE.check(new GateInput(before, SyntaxSettings.DEFAULTS, plan, after, target));
  }

  private static Document pass(Document before, EditPlan plan, GateTarget target, String name) {
    SourceText after = plan.apply(before.source()).text();
    GateVerdict verdict = check(before, plan, after, target);
    assertEquals(List.of(), Change.failures(verdict), name);
    return ((GateVerdict.Passed) verdict).after();
  }

  @Test
  void rightPlansPassAndCanBeUndone() {
    int tried = 0;
    for (int seed = 0; seed < SEEDS; seed++) {
      Random random = new Random(seed);
      Document before = document(random);
      Optional<Operation> found = operation(random, before);
      if (found.isEmpty()) {
        continue;
      }
      tried++;
      EditPlan plan = found.get().plan();
      Document after = pass(before, plan, found.get().target(), "seed " + seed);

      EditPlan inverse = plan.inverse(before, after);
      assertEquals(
          before.text(), pass(after, inverse, WHOLE, "undo, seed " + seed).text(), "seed " + seed);

      // What the journal records leads back to the bytes on disk.
      assertArrayEquals(
          Utf8.encode(before.text()),
          ByteEdit.apply(PlanBytes.of(inverse, after.source()), Utf8.encode(after.text())),
          "seed " + seed);

      Optional<Operation> second = operation(random, after);
      if (second.isPresent()) {
        Document last = pass(after, second.get().plan(), WHOLE, "second, seed " + seed);
        EditPlan both = plan.then(before, second.get().plan());
        // Once every line is gone the next one may end otherwise, which is no change of one step.
        boolean sameEnding =
            after.source().lineEndings().style() != LineEndings.Style.NONE
                || newline(before).equals("\n");
        if (sameEnding && changesEveryPart(before, both, last)) {
          assertEquals(
              last.text(), pass(before, both, WHOLE, "both, seed " + seed).text(), "seed " + seed);
        }
      }
    }
    assertTrue(tried > SEEDS / 2, "plans tried: " + tried);
  }

  /** Two changes of one part may undo each other, which the gate refuses as without effect. */
  private static boolean changesEveryPart(Document before, EditPlan plan, Document after) {
    List<StructuralDelta.Slot> slots = plan.expectedDelta().slots(before.allEntries().size());
    for (int i = 0; i < slots.size(); i++) {
      StructuralDelta.Slot slot = slots.get(i);
      if (slot.origin().isPresent()
          && slot.outline().isPresent()
          && before
              .source()
              .text(before.allEntries().get(slot.origin().getAsInt()).ownSpan())
              .equals(after.source().text(after.allEntries().get(i).ownSpan()))) {
        return false;
      }
    }
    return true;
  }

  /** The things that are made wrong. */
  private enum Violation {
    CHARACTER_IN_THE_TEXT,
    LINE_IN_THE_TEXT,
    REGIONS_LOST,
    CHANGE_NOT_DECLARED,
    CHANGE_TOO_MANY,
    NEWLINE_MISDECLARED,
    EDIT_LOST,
    OTHER_TARGET
  }

  @Test
  void aPlanWithOneThingWrongNeverPasses() {
    Map<Violation, Integer> tried = new EnumMap<>(Violation.class);
    for (int seed = 0; seed < 2 * SEEDS; seed++) {
      Random random = new Random(seed);
      Document before = document(random);
      Optional<Operation> found = operation(random, before);
      if (found.isEmpty()) {
        continue;
      }
      Violation violation = Violation.values()[random.nextInt(Violation.values().length)];
      Optional<GateVerdict> verdict = violate(random, violation, before, found.get());
      if (verdict.isPresent()) {
        tried.merge(violation, 1, Integer::sum);
        assertFalse(Change.failures(verdict.get()).isEmpty(), violation + " passes, seed " + seed);
      }
    }
    for (Violation violation : Violation.values()) {
      assertTrue(tried.getOrDefault(violation, 0) > 50, "tried: " + tried);
    }
  }

  private static Optional<GateVerdict> violate(
      Random random, Violation violation, Document before, Operation operation) {
    EditPlan plan = operation.plan();
    GateTarget target = operation.target();
    StructuralDelta delta = plan.expectedDelta();
    SourceText after = plan.apply(before.source()).text();
    int count = before.allEntries().size();
    return switch (violation) {
      case CHARACTER_IN_THE_TEXT -> {
        String text = after.text();
        if (text.isEmpty()) {
          yield Optional.empty();
        }
        int at = random.nextInt(text.length());
        char other = text.charAt(at) == 'q' ? 'w' : 'q';
        String wrong = text.substring(0, at) + other + text.substring(at + 1);
        yield Optional.of(check(before, plan, SourceText.of(wrong), target));
      }
      case LINE_IN_THE_TEXT -> {
        int at = after.lineCount() == 0 ? 0 : after.lineStart(random.nextInt(after.lineCount()));
        String line = after.lineCount() == 0 ? "x\n" : after.text(after.lineSpan(0));
        String wrong = after.text().substring(0, at) + line + after.text().substring(at);
        yield Optional.of(check(before, plan, SourceText.of(wrong), target));
      }
      case REGIONS_LOST ->
          Optional.of(check(before, new EditPlan(plan.edits(), List.of(), delta), after, target));
      case CHANGE_NOT_DECLARED -> {
        if (delta.entries().isEmpty()) {
          yield Optional.empty();
        }
        List<EntryChange> fewer = new ArrayList<>(delta.entries());
        fewer.remove(random.nextInt(fewer.size()));
        yield Optional.of(check(before, with(plan, fewer, delta.finalNewline()), after, target));
      }
      case CHANGE_TOO_MANY -> {
        List<EntryChange> more = new ArrayList<>(delta.entries());
        more.add(new Added(count, Change.outline("* n\n").entries().getFirst()));
        yield Optional.of(check(before, with(plan, more, delta.finalNewline()), after, target));
      }
      case NEWLINE_MISDECLARED -> {
        FinalNewline[] all = FinalNewline.values();
        FinalNewline other = all[(delta.finalNewline().ordinal() + 1 + random.nextInt(3)) % 4];
        yield Optional.of(check(before, with(plan, delta.entries(), other), after, target));
      }
      case EDIT_LOST -> {
        // Text without structure, whose loss can leave another right plan.
        if (delta.zerothSection().isPresent()) {
          yield Optional.empty();
        }
        List<TextEdit> fewer = new ArrayList<>(plan.edits());
        fewer.remove(random.nextInt(fewer.size()));
        EditPlan wrong = new EditPlan(fewer, plan.regions(), delta);
        SourceText text = wrong.apply(before.source()).text();
        yield Optional.of(check(before, wrong, text, target));
      }
      case OTHER_TARGET -> {
        if (count < 2 || !(target instanceof GateTarget.Located located)) {
          yield Optional.empty();
        }
        int other = (located.entry() + 1 + random.nextInt(count - 1)) % count;
        // An entry added at the end of one may well be for the next.
        if (delta.entries().stream().anyMatch(Added.class::isInstance)) {
          yield Optional.empty();
        }
        // The reference is still that of the right entry.
        yield Optional.of(
            check(
                before,
                plan,
                after,
                new GateTarget.Located(other, located.reference(), located.extent())));
      }
    };
  }

  private static EditPlan with(EditPlan plan, List<EntryChange> changes, FinalNewline newline) {
    return new EditPlan(
        plan.edits().stream().sorted(Comparator.comparingInt(TextEdit::start)).toList(),
        plan.regions(),
        new StructuralDelta(plan.expectedDelta().zerothSection(), changes, newline));
  }
}
