package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.application.Platform;
import orgami.app.session.Keeper;
import orgami.app.session.Session;
import orgami.app.session.SettingsLook;
import orgami.app.session.SettingsOutcome;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsPart;

/** Asks a session for what concerns the settings as a whole, and waits for the answers. */
public final class SettingsRequests {
  private final Session session;
  private final Optional<Keeper> keeper;

  public SettingsRequests(Session session, Optional<Keeper> keeper) {
    this.session = session;
    this.keeper = keeper;
  }

  public static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    question.accept(told -> {
      assertTrue(Platform.isFxApplicationThread());
      assertTrue(answer.getAndSet(told) == null, "told twice");
    });
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  public SettingsOutcome export(Path file, boolean replace) {
    return ask(done -> session.exportSettings(file, replace, keeper, done));
  }

  public SettingsLook look(Path file) {
    return ask(done -> session.lookAtSettings(file, done));
  }

  /** Looks at a file that can be read, and plans the import of some parts of it. */
  public ImportPlan plan(Path file, Set<SettingsPart> choice, Map<String, String> roots) {
    SettingsLook.Readable look = assertInstanceOf(SettingsLook.Readable.class, look(file));
    return assertInstanceOf(
            ImportPlan.Planned.class,
            SettingsRequests.<ImportPlan.Result>ask(
                done -> session.planImport(look, choice, roots, done)))
        .plan();
  }

  public SettingsOutcome carryOut(ImportPlan plan) {
    return ask(done -> session.importSettings(plan, keeper, done));
  }

  public SettingsOutcome restore() {
    return ask(done -> session.restoreSettings(keeper, done));
  }
}
