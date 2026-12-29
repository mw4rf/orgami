package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** F15: {@link AddNote}. */
final class F15Cases implements FeatureCases {
  private static final String[] LINES = {
    "one",
    "",
    "   ",
    "\ttwo",
    "# three",
    "* four",
    "- [ ] five",
    "SCHEDULED: <2024-01-02 Tue>",
    "CLOCK: [2024-01-02 Tue 08:00]--[2024-01-02 Tue 09:00] =>  1:00",
    ":Effort: 1:00",
    "- State \"WAIT\"       from \"TODO\"       [2024-01-02 Tue 08:00]",
    "\u6F22 \uD83D\uDE00\u00A0",
    "#+begin_src x\n* a\n#+end_src",
    ":END:",
    "#+begin_quote",
    "#+x: y",
    "a\rb",
    "CLOCK: [2024-01-02 Tue 08:00]",
    "\uD83D"
  };

  /** How many of the lines, from the first, can be in a note. */
  private static final int USUAL = 13;

  @Override
  public String feature() {
    return "F15";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of("org-add-note", (step, _, _) -> new AddNote(step.note()));
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, _, _) -> new AddNote(anyNote(random)));
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry("note-block-half", Deviation.refuses(Refusal.NOTE_READ_AS_STRUCTURE)),
        entry(
            "note-body-no-break-space",
            Deviation.writes(
                "org-defaults",
                """
                * TODO Walk
                - Note taken on [2024-02-29 Thu 14:05] \\\\
                  Rain is forecast.
                \u00A0Text
                """)),
        entry("note-body-orphan-end", Deviation.refuses(Refusal.LOG_READ_DIFFERENTLY)),
        entry("note-clock-like-line", Deviation.refuses(Refusal.NOTE_READ_AS_STRUCTURE)),
        entry("note-drawer-named-end", Deviation.refuses(Refusal.INVALID_DRAWER_NAME)),
        entry("note-drawer-named-properties", Deviation.refuses(Refusal.INVALID_DRAWER_NAME)),
        entry("note-drawer-like-line", Deviation.refuses(Refusal.NOTE_READ_AS_STRUCTURE)),
        entry("note-drawer-start-like-line", Deviation.refuses(Refusal.NOTE_READ_AS_STRUCTURE)),
        entry("note-keyword-like-line", Deviation.refuses(Refusal.NOTE_READ_AS_STRUCTURE)));
  }

  /**
   * With an entry after them the blanks do not end the file any more, and the record goes below
   * them (oracle {@code todo-mark-blank-lines-then-headline}).
   */
  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return !(one.name().equals("note-body-blanks-end-unfinished")
        && neighbours == HostileNeighbours.AFTER);
  }

  private static NoteInput anyNote(Random random) {
    return switch (random.nextInt(20)) {
      case 0 -> new NoteInput.Cancelled();
      case 1 -> new NoteInput.Unasked();
      default -> {
        int lines = random.nextInt(8) == 0 ? LINES.length : USUAL;
        StringBuilder text = new StringBuilder();
        for (int i = random.nextInt(5); i > 0; i--) {
          text.append(LINES[random.nextInt(lines)]).append(i > 1 ? "\n" : "");
        }
        yield new NoteInput.Text(text.toString());
      }
    };
  }
}
