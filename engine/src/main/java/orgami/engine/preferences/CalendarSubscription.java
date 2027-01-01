package orgami.engine.preferences;

import java.util.Optional;

/**
 * An item of {@code calendar.subscription}: a calendar that is published at an address.
 *
 * <p>The address often carries a key and is a secret (plan/SAFETY.md section 10): {@link #toString}
 * has neither it nor the name.
 *
 * @param url as the file has it: a whole address whose scheme is {@code https}, {@code webcal},
 *     {@code webcals}, or {@code http} if {@code allowHttp} is set, without a user name or a
 *     password. No other item has the same one
 * @param name what it is called; nothing for the name that the calendar gives itself
 * @param color as {@code #rrggbb}; nothing for the colour that the calendar gives itself
 * @param refreshMinutes how often it is fetched again
 * @param allowHttp whether an address without encryption is read
 */
public record CalendarSubscription(
    String url,
    Optional<String> name,
    Optional<String> color,
    int refreshMinutes,
    boolean allowHttp) {
  /** The limits of {@link #refreshMinutes}. */
  public static final int LEAST_REFRESH_MINUTES = 5;

  public static final int MOST_REFRESH_MINUTES = 10080;

  /** What applies to an item that does not say how often. */
  public static final int REFRESH_MINUTES = 60;

  @Override
  public String toString() {
    return "CalendarSubscription[refreshMinutes="
        + refreshMinutes
        + ", allowHttp="
        + allowHttp
        + "]";
  }
}
