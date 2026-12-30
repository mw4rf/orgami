package orgami.app.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Outcome;
import orgami.engine.write.OperationRequests;
import orgami.store.Assessment;
import orgami.store.EmacsPolicy;
import orgami.store.EntryRef;
import orgami.store.ReadOnlyReason;
import orgami.store.Refusal;
import orgami.store.UndoToken;
import orgami.store.WriteCoordinator;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** Whatever keeps a change from being made has its words in each language. */
class WriteBannersTest {
  private static final Path FILE = Path.of("/x/a.org").toAbsolutePath();

  private static WriteBanners banners(Language language) {
    return new WriteBanners(
        Messages.load(language), file -> file.getFileName().toString(), (_, _) -> {});
  }

  @ParameterizedTest
  @EnumSource
  void everyRefusalOfAnOperationHasItsWords(Language language) {
    Messages messages = Messages.load(language);
    for (var reason : orgami.engine.operations.Refusal.values()) {
      assertTrue(messages.find(reason.key()).isPresent(), reason.key());
      assertFalse(
          banners(language).text(new Refusal.ByOperation(reason.key())).contains(reason.key()));
    }
    for (String key :
        List.of(
            OperationRequests.NEEDS_INPUT,
            OperationRequests.SETTINGS_CHANGED,
            WriteCoordinator.NO_FINAL_NEWLINE,
            UndoRefusals.UNKNOWN,
            UndoRefusals.NOT_WRITTEN,
            UndoRefusals.CHANGED_SINCE,
            UndoRefusals.CREATED_FILE)) {
      assertTrue(messages.find(key).isPresent(), key);
    }
  }

  /** The name is that of the file, wherever the refusal comes from. */
  @Test
  void whatIsWrongWithANameIsNamed() {
    for (Refusal refusal :
        List.of(
            Refusal.Plain.FILE_NAME,
            new Refusal.ByOperation(orgami.engine.operations.Refusal.NAME_NOT_PORTABLE.key()))) {
      var outcome =
          new Outcome.Finished(
              "create-file",
              FILE.resolveSibling("Con.org"),
              new WriteResult.Refused(List.of(refusal)),
              Optional.empty());
      assertEquals(
          "This file cannot be made: Con is a name that Windows keeps for a device, not for a"
              + " file. Choose another name.",
          banners(Language.ENGLISH).of(outcome).orElseThrow().text());
      assertEquals(
          "Ce fichier ne peut pas être créé\u00a0: Con est un nom que Windows réserve à un"
              + " périphérique, pas à un fichier. Choisissez un autre nom.",
          banners(Language.FRENCH).of(outcome).orElseThrow().text());
    }
  }

  @ParameterizedTest
  @EnumSource
  void eachReasonOfThePolicyHasItsLineAndTheHolderIsNamed(Language language) {
    var lock =
        new Assessment.Locked(
            Path.of("/x/.#a.org").toAbsolutePath(),
            Optional.of(new Assessment.Holder("ann", "here", 7)),
            Optional.empty());
    var refusal =
        new Refusal.ByPolicy(
            List.of(
                new WritePolicy.Reason(EmacsPolicy.LOCKED, "/x/.#a.org", Optional.of(lock)),
                new WritePolicy.Reason(EmacsPolicy.AUTO_SAVED, "/x/#a.org#")));
    List<String> lines = banners(language).text(refusal).lines().toList();
    assertEquals(2, lines.size());
    for (String part : List.of("ann", "here", TestWorkspace.shown("/x/.#a.org"))) {
      assertTrue(lines.getFirst().contains(part), part);
    }
    assertTrue(lines.getLast().contains("/x/#a.org#"));
  }

  /** A key without a message throws. */
  @ParameterizedTest
  @EnumSource
  void everyRefusalOfTheStoreHasItsWords(Language language) {
    WriteBanners banners = banners(language);
    for (var plain : Refusal.Plain.values()) {
      assertFalse(banners.text(plain).isBlank());
    }
    for (var failure : EntryRef.Resolution.Failure.values()) {
      assertFalse(banners.text(new Refusal.EntryNotResolved(failure)).isBlank());
    }
    for (Refusal refusal :
        List.of(
            new Refusal.ReadOnlyFile(new ReadOnlyReason.TooLarge(2048, 1024)),
            new Refusal.WouldBeReadOnly(new ReadOnlyReason.TooLarge(2048, 1024)),
            new Refusal.WorkspaceReadOnly(Refusal.Part.JOURNAL, "/x"),
            new Refusal.OtherInstance(OptionalLong.empty()),
            new Refusal.WriteFailed(Refusal.Step.WRITE_TEMP, "/x", Optional.of(FILE)),
            new Refusal.WriteFailed(Refusal.Step.FILE_IN_USE, "/x", Optional.empty()),
            new Refusal.Defect("X"),
            new Refusal.ByPolicy(new WritePolicy.Reason("emacs.locked", "/x")),
            new Refusal.ByPolicy(new WritePolicy.Reason("emacs.auto-saved", "/x")),
            new Refusal.ByPolicy(new WritePolicy.Reason("new.kind", "/x")))) {
      assertFalse(banners.text(refusal).isBlank());
    }
  }

  @ParameterizedTest
  @EnumSource
  void aFileThatAnotherProgramHasOpenHasItsOwnWords(Language language) {
    WriteBanners banners = banners(language);
    assertNotEquals(
        banners.text(new Refusal.WriteFailed(Refusal.Step.REPLACE, "/x", Optional.empty())),
        banners.text(new Refusal.WriteFailed(Refusal.Step.FILE_IN_USE, "/x", Optional.empty())));
  }

  @ParameterizedTest
  @EnumSource
  void whatIsNotConfirmedSaysWhatTheFileHolds(Language language) {
    Messages messages = Messages.load(language);
    for (var step : WriteResult.Step.values()) {
      for (var holds : WriteResult.Holds.values()) {
        var result =
            new WriteResult.ReplacedNotConfirmed(
                step, "/x: failed", holds, Optional.empty(), new UndoToken(new UUID(0, 1), FILE));
        Banner banner =
            banners(language)
                .of(new Outcome.Finished("set-state", FILE, result, Optional.empty()))
                .orElseThrow();
        assertEquals(Banner.Tone.UNCONFIRMED, banner.tone());
        assertEquals(messages.text("write.unconfirmed.title", "a.org"), banner.title());
        assertTrue(banner.text().contains("/x: failed"));
      }
    }
  }

  @ParameterizedTest
  @EnumSource
  void theOtherEndsHaveTheirWords(Language language) {
    WriteBanners banners = banners(language);
    for (WriteResult result :
        List.of(
            new WriteResult.ChangedOnDisk(Optional.empty()),
            new WriteResult.RecoveryPending("/x"))) {
      assertEquals(
          Banner.Tone.REFUSAL,
          banners
              .of(new Outcome.Finished("set-state", FILE, result, Optional.empty()))
              .orElseThrow()
              .tone());
    }
    for (var obstacle : Outcome.Obstacle.values()) {
      assertFalse(banners.of(new Outcome.Blocked(FILE, obstacle)).orElseThrow().text().isBlank());
    }
  }
}
