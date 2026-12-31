package orgami.app.platform;

import java.awt.AWTException;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BaseMultiResolutionImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import orgami.app.platform.SystemPresence.Menu;

/**
 * The tray by AWT. Making one loads nothing of AWT, which begins with {@link #isSupported}. Its
 * thread ends by itself once the icon is gone, as there is nothing else of AWT.
 *
 * <p>No test runs this class: it acts on the screen of whoever runs them. It is not for macOS,
 * where AWT and JavaFX want the same main thread.
 */
final class AwtTray implements TrayToolkit {
  /** Null while there is none. */
  private TrayIcon icon;

  /** What a double click on the icon does, or a click on its message. */
  private Runnable open = () -> {};

  @Override
  public boolean isSupported() {
    return !GraphicsEnvironment.isHeadless() && SystemTray.isSupported();
  }

  @Override
  public void later(Runnable work) {
    EventQueue.invokeLater(work);
  }

  @Override
  public void show(Menu menu) throws AWTException, IOException {
    open = menu.open();
    // A menu that is open is not changed under the pointer: the next one is another one.
    PopupMenu popup = popup(menu);
    if (icon != null) {
      icon.setPopupMenu(popup);
      icon.setToolTip(menu.tooltip());
      return;
    }
    SystemTray tray = SystemTray.getSystemTray();
    TrayIcon made = new TrayIcon(image(tray.getTrayIconSize()), menu.tooltip(), popup);
    made.setImageAutoSize(true);
    made.addActionListener(_ -> open.run());
    tray.add(made);
    icon = made;
  }

  private static PopupMenu popup(Menu menu) {
    PopupMenu popup = new PopupMenu();
    for (SystemPresence.Line line : menu.lines()) {
      if (line.text().isEmpty()) {
        popup.addSeparator();
        continue;
      }
      MenuItem item = new MenuItem(TrayPresence.label(line));
      item.setEnabled(line.action().isPresent());
      line.action().ifPresent(action -> item.addActionListener(_ -> action.run()));
      popup.add(item);
    }
    return popup;
  }

  private static Image image(Dimension size) throws IOException {
    int pixels = Math.max(size.width, size.height);
    // The second one is for a screen with twice the pixels.
    return new BaseMultiResolutionImage(image(pixels), image(pixels * 2));
  }

  private static Image image(int pixels) throws IOException {
    try (InputStream stream = AppIcon.open(AppIcon.sizeFor(pixels))) {
      // Of its own: ImageIO would put a file in the directory for temporary ones.
      return ImageIO.read(new MemoryCacheImageInputStream(stream));
    }
  }

  @Override
  public void message(String title, String body) {
    icon.displayMessage(title, body, TrayIcon.MessageType.NONE);
  }

  @Override
  public void remove() {
    if (icon != null) {
      TrayIcon gone = icon;
      icon = null;
      SystemTray.getSystemTray().remove(gone);
    }
  }
}
