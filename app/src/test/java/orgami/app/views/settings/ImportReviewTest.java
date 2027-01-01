package orgami.app.views.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.views.preferences.SettingTitles;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsChange;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsReader;

/** The review of an import while its questions are answered late, in another order, or never. */
@ExtendWith(HeadlessFx.class)
class ImportReviewTest {
  private static final Path NEW = Path.of("new").toAbsolutePath();

  private static final String HERE = "[orgami_settings]\nformat = 1\n";
  private static final String THERE =
      HERE
          + """
          [preferences]
          text = '''
          [workspace]
          roots = ["~/gone"]
          '''
          [places]
          pinned = ["editor ~/gone/a.org"]
          """;

  private record Question(
      Set<SettingsPart> choice, Map<String, String> roots, Consumer<ImportPlan.Result> answer) {}

  private final List<Question> questions = new ArrayList<>();
  private final List<String> events = new ArrayList<>();
  private ImportReview review;

  private static SettingsReader.Read read(String text) {
    return assertInstanceOf(
        SettingsReader.Read.class,
        SettingsReader.read(text.getBytes(StandardCharsets.UTF_8), Arrangement.PATHS));
  }

  private static ImportPlan.Result plan(Set<SettingsPart> choice, Map<String, String> roots) {
    SettingsFile here = read(HERE).file();
    return ImportPlan.of(here, read(THERE), choice, roots, "/home/zqx", NEW.toString()::equals);
  }

  @BeforeEach
  void show() {
    Messages messages = Messages.load(Language.ENGLISH);
    ImportPlan first =
        assertInstanceOf(ImportPlan.Planned.class, plan(SettingsPart.ALL, Map.of())).plan();
    HeadlessFx.run(() -> {
      review =
          new ImportReview(
              messages,
              new SettingsTexts(messages, ZoneOffset.UTC),
              first,
              new ImportReview.Host() {
                @Override
                public void plan(
                    Set<SettingsPart> choice,
                    Map<String, String> roots,
                    Consumer<ImportPlan.Result> answer) {
                  questions.add(new Question(choice, roots, answer));
                }

                @Override
                public void chooseFolder(String title, Consumer<Path> chosen) {
                  chosen.accept(NEW);
                }

                @Override
                public List<SettingTitles.Group<SettingsChange>> named(
                    List<SettingsChange> changes) {
                  return List.of(
                      new SettingTitles.Group<>(
                          Optional.empty(),
                          changes.stream()
                              .map(change ->
                                  new SettingTitles.Named<>(change.key().toString(), change))
                              .toList()));
                }

                @Override
                public void carryOut(ImportPlan plan) {
                  events.add("import " + plan.chosen());
                }

                @Override
                public void refuse(ImportPlan.Refused why) {
                  events.add("refused " + why.reason());
                }

                @Override
                public void cancel() {
                  events.add("cancelled");
                }
              });
      new Scene(review, 560, 600);
      review.applyCss();
      review.layout();
    });
  }

  private Button button(String text) {
    return review.lookupAll(".button").stream()
        .map(Button.class::cast)
        .filter(button -> button.getText().equals(text))
        .findFirst()
        .orElseThrow();
  }

  private void tick(String text) {
    review.lookupAll(".check-box").stream()
        .map(CheckBox.class::cast)
        .filter(box -> box.getText().equals(text))
        .forEach(CheckBox::fire);
  }

  private boolean isSaid(String text) {
    return review.lookupAll(".label").stream()
        .anyMatch(node -> ((Labeled) node).getText().equals(text));
  }

  private void answer(int question) {
    Question asked = questions.get(question);
    asked.answer().accept(plan(asked.choice(), asked.roots()));
  }

  @Test
  void onlyTheAnswerToTheLastQuestionCounts() {
    HeadlessFx.run(() -> {
      assertFalse(button("Import").isDisabled());
      button("Choose…").fire();
      tick("Pinned files");
      assertEquals(2, questions.size());
      assertEquals(Set.of(SettingsPart.PREFERENCES), questions.get(1).choice());
      assertEquals(Set.of("~/gone"), questions.get(1).roots().keySet());
      assertTrue(button("Import").isDisabled());
      answer(0);
      assertTrue(button("Import").isDisabled());
      assertTrue(isSaid("Not on this computer"));
      answer(1);
      assertFalse(button("Import").isDisabled());
      assertTrue(isSaid("On this computer: " + NEW));
      button("Import").fire();
      assertEquals(List.of("import [PREFERENCES]"), events);
      // It waits for the end, which the window tells.
      assertTrue(button("Cancel").isDisabled());
    });
  }

  @Test
  void aQuestionWithoutAnswerCanBeLeft() {
    HeadlessFx.run(() -> {
      tick("Preferences");
      assertTrue(button("Import").isDisabled());
      button("Cancel").fire();
      answer(0);
      assertEquals(List.of("cancelled"), events);
    });
  }

  @Test
  void aRefusalEndsTheReview() {
    HeadlessFx.run(() -> {
      tick("Pinned files");
      questions
          .getFirst()
          .answer()
          .accept(new ImportPlan.Refused(ImportPlan.Reason.NOT_REBASED, List.of()));
      button("Cancel").fire();
      assertEquals(List.of("refused NOT_REBASED"), events);
    });
  }
}
