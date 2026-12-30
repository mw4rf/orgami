package orgami.orgcore.diary;

/** The order in which the {@code diary-} forms write a date: {@code calendar-date-style}. */
public enum DateOrder {
  /** {@code american}, the default of Emacs. */
  MONTH_DAY_YEAR,
  /** {@code european}. */
  DAY_MONTH_YEAR,
  /** {@code iso}. */
  YEAR_MONTH_DAY
}
