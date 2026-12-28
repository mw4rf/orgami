package orgami.orgcore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ModuleInfoTest {
  @Test
  void nameMatchesRootPackage() {
    assertEquals(ModuleInfo.class.getPackageName(), ModuleInfo.NAME);
  }
}
