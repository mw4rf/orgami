package orgami.cli.apply;

/** The command ends before there is a change to plan. The message never quotes a file. */
final class Stopped extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final int status;

  private Stopped(int status, String message) {
    super(message, null, false, false);
    this.status = status;
  }

  /** The arguments are wrong, or designate nothing or several things. */
  static Stopped wrong(String message) {
    return new Stopped(ApplyCommand.WRONG_ARGUMENTS, message);
  }

  /** The arguments are right, and the change is not possible. */
  static Stopped refused(String message) {
    return new Stopped(ApplyCommand.REFUSED, message);
  }

  int status() {
    return status;
  }
}
