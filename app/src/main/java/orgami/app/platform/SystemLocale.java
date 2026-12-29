package orgami.app.platform;

import java.util.Locale;

/** The language of the system. The only reader of the default locale in the application. */
public final class SystemLocale {
  private SystemLocale() {}

  /** Returns the locale that the user chose for interfaces. */
  public static Locale current() {
    return Locale.getDefault(Locale.Category.DISPLAY);
  }
}
