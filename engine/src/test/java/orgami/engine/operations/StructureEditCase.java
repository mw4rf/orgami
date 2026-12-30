package orgami.engine.operations;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.operations.CaseForm.Symbol;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;

/**
 * A case {@code edit-structure-*} for the tests of the commands of the editor, which are in another
 * package. Its input and its result have the caret as {@code <!>} and the other end of the
 * selection as {@code <@>}.
 *
 * @param command the command of Org that the form of the case calls
 * @param again whether the form says that the command before was the same
 * @param keys what is typed at the prompt; may be empty
 * @param fails whether Emacs ends in an error
 * @param scheduled the date with which the form calls {@code org-schedule} after the command
 */
public record StructureEditCase(
    String name,
    String input,
    String expected,
    Preferences preferences,
    String command,
    boolean again,
    String keys,
    LocalDateTime time,
    NoteInput note,
    boolean fails,
    Optional<LocalDate> scheduled) {
  private static final Set<String> COMMANDS =
      Set.of(
          "org-toggle-heading",
          "org-todo",
          "org-timestamp",
          "org-timestamp-inactive",
          "org-do-promote",
          "org-do-demote",
          "org-promote-subtree",
          "org-demote-subtree",
          "org-metaup",
          "org-metadown",
          "org-drag-element-backward",
          "org-insert-drawer",
          "org-insert-property-drawer");

  /** Returns every case, once for each of its profiles. */
  public static List<StructureEditCase> all() {
    List<StructureEditCase> cases = new ArrayList<>();
    OperationCase.all().values().stream()
        .filter(one -> one.name().startsWith("edit-structure-"))
        .forEach(one -> one.profiles().forEach(profile -> cases.add(of(one, profile))));
    return cases;
  }

  private static StructureEditCase of(OperationCase one, String profile) {
    Step step = one.steps().getFirst();
    List<String> words = new ArrayList<>();
    collect(step.arguments(), words);
    // The names after "setq this-command" and "setq last-command" are no calls.
    int last = words.indexOf("last-command");
    String command = "";
    for (int i = 0; i < words.size(); i++) {
      boolean set = i > 1 && Set.of("this-command", "last-command").contains(words.get(i - 2));
      command = !set && COMMANDS.contains(words.get(i)) ? words.get(i) : command;
    }
    return new StructureEditCase(
        one.name().substring("edit-structure-".length()) + " " + profile,
        one.input(),
        one.expected(profile),
        Profiles.preferences(profile, one.settings()),
        command,
        last >= 0,
        step.input().orElse(""),
        step.time(),
        step.note(),
        one.fails(),
        scheduled(step.arguments()));
  }

  /** Finds {@code (org-schedule nil "2024-02-29")}. */
  private static Optional<LocalDate> scheduled(List<?> form) {
    if (!form.isEmpty() && form.getFirst().equals(new Symbol("org-schedule"))) {
      return Optional.of(LocalDate.parse((String) form.getLast()));
    }
    return form.stream()
        .filter(List.class::isInstance)
        .flatMap(item -> scheduled((List<?>) item).stream())
        .findFirst();
  }

  private static void collect(List<?> form, List<String> words) {
    for (Object item : form) {
      if (item instanceof List<?> list) {
        collect(list, words);
      } else if (item instanceof Symbol(String name)) {
        words.add(name);
      }
    }
  }

  @Override
  public String toString() {
    return name;
  }
}
