package orgami.checks;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Runs the guard on the repository (AGENTS.md §2 rule 2, DEC-017). */
class ConfidentialityTest {
  @Test
  void noOrgFileOutsideAllowedDirectories() throws IOException {
    List<String> offences =
        OrgFileGuard.findMisplacedOrgFiles(Repository.root(), OrgFileGuard.ALLOWED_DIRECTORIES);

    if (!offences.isEmpty()) {
      fail(
          "Org files outside "
              + OrgFileGuard.ALLOWED_DIRECTORIES
              + " (see fixtures/README.md):\n  "
              + String.join("\n  ", offences));
    }
  }
}
