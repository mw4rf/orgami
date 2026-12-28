package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

class OracleModuleTest {
  @Test
  void engineIsOnTheTestClassPath() {
    assertNotNull(getClass().getResource("/orgami/engine/ModuleInfo.class"));
  }
}
