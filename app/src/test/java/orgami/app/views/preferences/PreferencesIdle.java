package orgami.app.views.preferences;

/** For the tests of other packages that change something in the window of the preferences. */
public final class PreferencesIdle {
  private PreferencesIdle() {}

  /** Whether every change asked for has come to its end; on the JavaFX Application Thread. */
  public static boolean isIdle(PreferencesWindow window) {
    return window.isIdle();
  }
}
