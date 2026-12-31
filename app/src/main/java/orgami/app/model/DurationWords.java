package orgami.app.model;

import java.math.BigDecimal;
import orgami.app.i18n.Messages;
import orgami.engine.report.DurationStyle;

/** Says how long something took, in the form that the preferences want. */
public final class DurationWords {
  private DurationWords() {}

  /** Returns {@code 26:05}, {@code 1d 2:05} or {@code 26.08h} as the language writes it. */
  public static String of(Messages messages, DurationStyle style, BigDecimal seconds) {
    DurationStyle.Parts parts = style.parts(seconds);
    return switch (style.display()) {
      case HOURS -> parts.time();
      case DAYS ->
          parts.days().isEmpty()
              ? parts.time()
              : messages.text("duration.days", parts.days(), parts.time());
      case DECIMAL -> messages.text("duration.decimal", messages.decimal(parts.time()));
    };
  }
}
