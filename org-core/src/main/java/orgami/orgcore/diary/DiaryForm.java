package orgami.orgcore.diary;

import java.util.Optional;

/** The functions that are read, with the number of arguments that each takes in Emacs. */
public enum DiaryForm {
  ORG_ANNIVERSARY("org-anniversary", 3, 4),
  DIARY_ANNIVERSARY("diary-anniversary", 2, 4),
  DIARY_FLOAT("diary-float", 3, 5),
  DIARY_BLOCK("diary-block", 6, 7),
  DIARY_CYCLIC("diary-cyclic", 4, 5),
  DIARY_DATE("diary-date", 3, 4),
  ORG_CLASS("org-class", 7, Integer.MAX_VALUE);

  private final String function;
  private final int least;
  private final int most;

  DiaryForm(String function, int least, int most) {
    this.function = function;
    this.least = least;
    this.most = most;
  }

  /** Returns the name of the function. */
  public String function() {
    return function;
  }

  boolean takes(int arguments) {
    return least <= arguments && arguments <= most;
  }

  static Optional<DiaryForm> named(String function) {
    for (DiaryForm form : values()) {
      if (form.function.equals(function)) {
        return Optional.of(form);
      }
    }
    return Optional.empty();
  }
}
