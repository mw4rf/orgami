package orgami.engine.agenda;

import java.util.Optional;

/**
 * The repeat of a late date that falls on today. Emacs does not list it: today has the reminder of
 * the late date only, without a time.
 *
 * @param time the time in the timestamp, else in the headline; nothing for the whole day
 */
public record DueRepeat(Optional<TimeOfDay> time) {}
