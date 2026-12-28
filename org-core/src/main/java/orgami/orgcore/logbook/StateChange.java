package orgami.orgcore.logbook;

import java.util.Optional;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TimestampNode;

/**
 * {@code State "DONE" from "TODO" [2026-12-02 Wed 10:00]}.
 *
 * @param to the new keyword, without quotes; nothing if it was removed
 * @param from the old keyword, without quotes; nothing if there was none
 */
public record StateChange(
    Span span, Optional<Span> to, Optional<Span> from, TimestampNode at, Optional<Span> note)
    implements LogRecord {}
