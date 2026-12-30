package orgami.app.shell;

/** What is captured from the window as a strip is written as it is from any other. */
class CaptureInStripTest extends CaptureTest {
  @Override
  String layout() {
    return "\n[ui]\nlayout = \"strip\"\n";
  }
}
