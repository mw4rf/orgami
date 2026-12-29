package orgami.engine.operations;

import java.util.Map;

/**
 * F21: {@link CreateFile}, which CreateFileTest covers. The cases create files through captures,
 * and are replayed with {@link CaptureEntry}.
 */
final class F21Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F21";
  }

  @Override
  public Map<String, String> notReplayed() {
    return Map.of(
        "capture-new-file-in-new-directory",
        "the coordinator refuses to create a directory, see CreateFileTest and CaptureEntryTest");
  }
}
