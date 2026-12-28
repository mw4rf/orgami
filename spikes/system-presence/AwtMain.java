package presence;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import javafx.application.Platform;

/**
 * The menu-bar item of the JDK. {@code TrayIcon.displayMessage} is not called: it goes through
 * NSUserNotificationCenter, deprecated since macOS 11, and could ask a permission question.
 */
final class AwtMain implements Presence {
  private TrayIcon icon;

  public static void main(String[] args) {
    Shell.run(Options.parse(args), new AwtMain());
  }

  @Override
  public void install(Shell shell) {
    // Never wait for the AWT thread from the JavaFX thread: AWT needs the main thread to start.
    Shell.daemon("awt-start", () -> EventQueue.invokeLater(() -> add(shell)));
  }

  private void add(Shell shell) {
    long before = System.nanoTime();
    Shell.log("awt: supported=" + SystemTray.isSupported());
    BufferedImage image = new BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    graphics.setColor(Color.BLACK);
    graphics.fillOval(4, 4, 10, 10);
    graphics.dispose();
    PopupMenu menu = new PopupMenu();
    MenuItem capture = new MenuItem("Quick capture...");
    capture.addActionListener(e -> Platform.runLater(() -> shell.openCapture("awt menu")));
    menu.add(capture);
    icon = new TrayIcon(image, "orgami", menu);
    try {
      SystemTray.getSystemTray().add(icon);
    } catch (AWTException e) {
      Shell.log("awt: " + e);
      return;
    }
    Shell.log(
        "awt: icons=" + SystemTray.getSystemTray().getTrayIcons().length
            + " size=" + icon.getSize() + " start-ms=" + (System.nanoTime() - before) / 1_000_000);
  }

  @Override
  public void uninstall() {
    EventQueue.invokeLater(() -> {
      SystemTray.getSystemTray().remove(icon);
      Shell.log("awt: removed");
    });
  }
}
