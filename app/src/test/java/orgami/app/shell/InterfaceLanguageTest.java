package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateWords;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/** The language is that of the interface only: files are written as {@code [format]} says. */
@ExtendWith(HeadlessFx.class)
class InterfaceLanguageTest {
  @TempDir private Path directory;

  @ParameterizedTest
  @EnumSource
  void theBytesOfTheFilesAreThoseOfTheFormatInEveryLanguage(Language language) {
    TestWorkspace files = new TestWorkspace(directory);
    try {
      files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
      files.today = LocalDate.of(2024, 2, 29);
      Messages messages = Messages.load(language);
      String code = language == Language.FRENCH ? "fr" : "en";
      EntryWindow window =
          EntryWindow.of(
              files,
              messages,
              "* TODO A\nSCHEDULED: <2024-02-28 Wed +1w>\n* TODO B\n",
              "log.done = \"time\"\nlog.into_drawer = \"LOGBOOK\"\nui.language = \""
                  + code
                  + "\"\n");
      window.select("A");
      window.run(CommandId.MARK_DONE);
      String repeated =
          "* TODO A\nSCHEDULED: <2024-03-06 Wed +1w>\n"
              + ":PROPERTIES:\n:LAST_REPEAT: [2024-02-29 Thu 14:05]\n:END:\n"
              + ":LOGBOOK:\n- State \"DONE\"       from \"TODO\"       [2024-02-29 Thu 14:05]\n:END:\n";
      window.awaitFile(repeated + "* TODO B\n");
      window.select("B");
      window.run(CommandId.MARK_DONE);
      window.awaitFile(repeated + "* DONE B\nCLOSED: [2024-02-29 Thu 14:05]\n");
      // While what is shown is in the language of the interface.
      assertEquals(language == Language.FRENCH ? "Fichier" : "File", messages.text("menu.file"));
      assertEquals(
          language == Language.FRENCH ? "Mercredi 6 mars 2024" : "Wednesday 6 March 2024",
          fx(() -> new DateWords(messages, files.today).title(LocalDate.of(2024, 3, 6))));
    } finally {
      files.close();
    }
  }
}
