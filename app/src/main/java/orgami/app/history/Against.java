package orgami.app.history;

import java.util.Objects;
import orgami.engine.history.VersionId;

/** What the version that is shown is compared with. */
public sealed interface Against {
  /** The version before it. */
  record Before() implements Against {}

  /** The note as it is now. */
  record Now() implements Against {}

  /** One version, as long as the version that was opened with it is shown. */
  record Given(VersionId version) implements Against {
    public Given {
      Objects.requireNonNull(version);
    }
  }
}
