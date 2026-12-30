package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.TasksDump;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/** What waits for what, against {@code org-todo} and the agenda, for each entry of each dump. */
class DependenciesTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);

  static List<TasksDump> dumps() {
    return TasksDump.all("blocked");
  }

  /** Returns the fields of the entries by line; the first line is 1. */
  private static Map<Integer, Map<String, String>> entries(TasksDump dump) {
    Map<Integer, Map<String, String>> entries = new TreeMap<>();
    Map<String, String> fields = null;
    for (String line : dump.lines()) {
      String[] parts = line.split(": ", 2);
      if (parts[0].equals("entry")) {
        fields = new HashMap<>();
        entries.put(Integer.valueOf(parts[1]), fields);
      } else {
        fields.put(parts[0], parts[1]);
      }
    }
    return entries;
  }

  @ParameterizedTest
  @MethodSource("dumps")
  void aStateIsRefusedWhereOrgRefusesIt(TasksDump dump) {
    OrgFile file = dump.file();
    Map<Integer, String> org = new TreeMap<>();
    entries(dump).forEach((line, fields) -> org.put(line, fields.getOrDefault("refused", "no")));

    Map<Integer, String> here = new TreeMap<>();
    List<EntryInfo> all = FileOutline.of(file).entries();
    for (int i = 0; i < all.size(); i++) {
      Outcome outcome =
          new SetState(Optional.of("DONE"), new NoteInput.Unasked())
              .plan(
                  new Situation(file, OptionalInt.of(i), dump.preferences(), TODAY.atTime(14, 5)));
      here.put(all.get(i).line() + 1, refusal(outcome));
    }
    assertEquals(org, here);
  }

  private static String refusal(Outcome outcome) {
    return outcome instanceof Outcome.Refused refused
        ? switch (refused.reason()) {
          case BLOCKED_BY_CHILD, BLOCKED_BY_EARLIER -> "entry";
          case BLOCKED_BY_CHECKBOX -> "checkbox";
          // The change is refused for the way the headline is written, a tab after the keyword.
          case HEADLINE_READ_DIFFERENTLY -> "no";
          default -> refused.reason().name();
        }
        : "no";
  }

  @ParameterizedTest
  @MethodSource("dumps")
  void listsShowThemAsTheAgendaDoes(TasksDump dump) {
    Map<Integer, String> org = new LinkedHashMap<>();
    entries(dump)
        .forEach((line, fields) -> {
          if (fields.containsKey("listed") && !fields.get("listed").equals("hidden")) {
            org.put(line, fields.get("listed"));
          }
        });

    Map<Integer, String> here = new TreeMap<>();
    for (ViewResult.Row row : rows(dump, "todo:active")) {
      here.put(row.entry().line() + 1, row.blocked() ? "dimmed" : "plain");
    }
    assertEquals(org, here);
  }

  /** Those that are left out of the lists cannot be found by a list; the others all are. */
  @ParameterizedTest
  @MethodSource("dumps")
  void theQueryFindsThem(TasksDump dump) {
    List<Integer> org = new ArrayList<>();
    entries(dump)
        .forEach((line, fields) -> {
          if (fields.containsKey("blocked")
              && fields.containsKey("listed")
              && !fields.get("listed").equals("hidden")) {
            org.add(line);
          }
        });
    assertEquals(
        org, rows(dump, "blocked").stream().map(row -> row.entry().line() + 1).sorted().toList());
  }

  private static List<ViewResult.Row> rows(TasksDump dump, String query) {
    Preferences preferences = dump.preferences();
    ViewPreferences view =
        orgami.engine.Files.preferences(
                "[[view]]\nname = \"v\"\n[[view.block]]\nquery = \"" + query + "\"")
            .views()
            .getFirst();
    return new ViewEvaluator(preferences, (files, first, last, today) -> List.of())
        .evaluate(view, List.of(FileOutline.of(dump.file())), TODAY).blocks().stream()
            .flatMap(block -> block.groups().stream())
            .flatMap(group -> group.rows().stream())
            .toList();
  }
}
