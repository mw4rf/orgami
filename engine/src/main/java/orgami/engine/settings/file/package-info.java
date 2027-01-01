/**
 * The settings file: every setting of orgami in one TOML text, to set up another computer
 * (plan/CONFIG.md §20, DEC-054). The package above this one is about the settings that Org files
 * have of themselves, which is another matter.
 *
 * <p>No clock and no thread, and no file but in {@link orgami.engine.settings.file.SettingsFolder},
 * which reads the application directory and alone writes in it. What a settings file holds is the
 * user's: no {@code toString}, no message of an exception and no line of the log of this package
 * has any of it.
 */
package orgami.engine.settings.file;
