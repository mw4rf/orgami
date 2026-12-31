package orgami.app.views.preferences;

import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;

/**
 * What decides on the sentence of some fields, and on whether they can be used.
 *
 * @param place where the item in the menu bar is on this system
 * @param system the running one
 */
record Host(Place place, OperatingSystem system) {}
