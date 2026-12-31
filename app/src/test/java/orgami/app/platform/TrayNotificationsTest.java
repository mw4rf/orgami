package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import orgami.app.platform.SystemNotifications.Note;
import orgami.app.platform.SystemNotifications.State;
import orgami.app.platform.SystemPresence.Menu;

/** The notifications at the icon in the tray, without a tray: nothing of AWT is called here. */
class TrayNotificationsTest {
  private final List<String> calls = new ArrayList<>();
  private final List<String> done = new ArrayList<>();
  private Optional<Menu> shown = Optional.empty();
  private long now = Long.MAX_VALUE - 5;
  private boolean failing;

  /** Everything runs at once: the threads are for {@link TrayPresenceTest}. */
  private final TrayPresence tray =
      new TrayPresence(
          new TrayToolkit() {
            @Override
            public boolean isSupported() {
              calls.add("supported");
              return true;
            }

            @Override
            public void later(Runnable work) {
              calls.add("later");
              work.run();
            }

            @Override
            public void show(Menu menu) {
              shown = Optional.of(menu);
            }

            @Override
            public void message(String title, String body) {
              if (failing) {
                throw new NoClassDefFoundError("made by the test");
              }
              calls.add(title + ", " + body);
            }

            @Override
            public void remove() {
              shown = Optional.empty();
            }
          },
          Runnable::run,
          () -> now);

  private final SystemNotifications system = SystemNotifications.of(tray).orElseThrow();

  TrayNotificationsTest() {
    system.setOnClick(done::add);
    system.setOnChange(() -> done.add("change"));
  }

  private void showIcon() {
    tray.showMenu(new Menu("", List.of(), () -> done.add("window")));
  }

  private void click() {
    shown.orElseThrow().open().run();
  }

  @Test
  void theToolkitIsNotTouchedToSayThatThereIsNoIcon() {
    assertEquals(State.NO_ICON, system.open(true));
    system.remove("a");
    system.close();
    assertEquals(List.of(), calls);
  }

  @Test
  void theyFollowTheIcon() {
    showIcon();
    showIcon();
    assertEquals(List.of("change"), done);
    assertEquals(State.ALLOWED, system.open(false));

    tray.hideMenu();
    assertEquals(List.of("change", "change"), done);
    assertEquals(State.NO_ICON, system.open(false));
    var failure =
        assertThrows(
            CompletionException.class, () -> system.post(new Note("k", "secret", "secret", true)));
    assertInstanceOf(IllegalStateException.class, failure.getCause());
    assertFalse(failure.toString().contains("secret"));
  }

  /** The toolkit does not tell the two clicks apart. */
  @Test
  void theFirstClickSoonAfterAMessageIsForIt() {
    showIcon();
    done.clear();
    system.open(false);
    system.post(new Note("k", "Title", "Body", true));
    assertEquals("Title, Body", calls.getLast());

    // The counter of the system goes from its end to its beginning.
    now += 10;
    click();
    click();
    assertEquals(List.of("k", "window"), done);

    system.post(new Note("l", "Title", "Body", true));
    now += TrayPresence.MESSAGE_STAYS.toNanos();
    click();
    assertEquals(List.of("k", "window", "window"), done);
  }

  @Test
  void aClickAfterTheEndIsForNobody() {
    showIcon();
    system.post(new Note("k", "Title", "Body", true));
    done.clear();
    system.close();
    click();
    assertEquals(List.of(), done);
  }

  @Test
  void aFailureOfTheToolkitComesBack() {
    showIcon();
    failing = true;
    assertThrows(
        CompletionException.class, () -> system.post(new Note("k", "Title", "Body", true)));
  }
}
