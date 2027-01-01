/**
 * Calendars that are published at an address. An {@link orgami.engine.calendars.Address} is what
 * the preferences name, a {@link orgami.engine.calendars.Fetch} asks it once for its file, and
 * {@link orgami.engine.calendars.HttpFetch} does so over the network. No other package of orgami
 * reaches the network (plan/TESTING.md §7, A10), and this one only ever sends a request for a file
 * (plan/SAFETY.md §10).
 */
package orgami.engine.calendars;
