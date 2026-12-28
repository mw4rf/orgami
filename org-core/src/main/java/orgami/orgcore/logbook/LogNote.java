package orgami.orgcore.logbook;

import java.util.Optional;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TimestampNode;

/**
 * Any other record: words and an inactive timestamp, such as {@code Note taken on [2026-12-02 Wed
 * 10:00] \\}.
 *
 * @param label the words before the timestamp; nothing if there are none
 */
public record LogNote(Span span, Optional<Span> label, TimestampNode at, Optional<Span> note)
    implements LogRecord {}
