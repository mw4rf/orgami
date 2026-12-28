package orgami.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;

class RealFileOpsTest extends FileOpsContract {
  @TempDir Path temporary;

  @Override
  FileOps ops() {
    return new RealFileOps();
  }

  @Override
  Path directory() throws IOException {
    return temporary.toRealPath();
  }

  @Override
  void putLink(Path link, Path target) throws IOException {
    Files.createSymbolicLink(link, target);
  }
}
