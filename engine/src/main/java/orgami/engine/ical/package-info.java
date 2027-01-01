/**
 * Calendars in the format iCalendar (RFC 5545). The export of entries to orgami's own file: {@link
 * orgami.engine.ical.CalendarExport} makes the text, {@link orgami.engine.ical.CalendarFile}
 * decides whether it may be written at a path. And the files of other programs, which are only
 * read: {@link orgami.engine.ical.ReadCalendar}, with what takes place, {@link
 * orgami.engine.ical.Occurrence}, and what is to be done, {@link orgami.engine.ical.ReadTask}.
 */
package orgami.engine.ical;
