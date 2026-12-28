package presence;

/** The window alone, to compare with. */
final class BaselineMain implements Presence {
  public static void main(String[] args) {
    Shell.run(Options.parse(args), new BaselineMain());
  }

  @Override
  public void install(Shell shell) {}

  @Override
  public void uninstall() {}
}
