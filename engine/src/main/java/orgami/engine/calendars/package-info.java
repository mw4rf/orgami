/**
 * Calendars that are published at an address. An {@link orgami.engine.calendars.Address} is what
 * the preferences name, a {@link orgami.engine.calendars.Fetch} asks it once for its file, and
 * {@link orgami.engine.calendars.HttpFetch} does so over the network. {@link
 * orgami.engine.calendars.Subscriptions} asks the addresses of the preferences now and then, keeps
 * what was read last, and says how each stands. No other package of orgami reaches the network
 * (plan/TESTING.md §7, A10), and this one only ever sends a request for a file (plan/SAFETY.md
 * §10).
 */
package orgami.engine.calendars;
