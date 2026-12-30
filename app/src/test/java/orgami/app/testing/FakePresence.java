package orgami.app.testing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.application.Platform;
import orgami.app.platform.GlobalShortcut;
import orgami.app.platform.SystemPresence;

/** Stands in for the menu bar and the keys of the system. It fails where a test wants it to. */
public final class FakePresence implements SystemPresence {
  /** What a test can have fail. */
  public enum Call {
    PREPARE,
    SHOW_MENU,
    HIDE_MENU,
    SET_SHORTCUT,
    REMOVE_SHORTCUT,
    BRING_TO_FRONT,
    CLOSE
  }

  /** The calls that fail, as if a function of the system was missing. */
  public final Set<Call> failing = new HashSet<>();

  /** Where the item is. */
  public Place place = Place.MENU_BAR;

  /** Whether the system has a place for the item, which it says when it is asked. */
  public volatile boolean hasPlace = true;

  /** Whether the menu is refused after the call, as the tray does. */
  public boolean refusing;

  /** Told of each call before it is made: what is on disk then is what a death there leaves. */
  public volatile Consumer<Call> before = _ -> {};

  private final List<Call> calls = new ArrayList<>();
  private Optional<List<Line>> menu = Optional.empty();
  private String tooltip = "";
  private Optional<GlobalShortcut> shortcut = Optional.empty();
  private Runnable pressed = () -> {};

  /** The lines in the menu bar; nothing without the item. On the JavaFX thread, as what follows. */
  public Optional<List<Line>> menu() {
    return menu;
  }

  public String tooltip() {
    return tooltip;
  }

  public List<String> texts() {
    return menu.orElseThrow().stream().map(Line::text).toList();
  }

  /** Chooses a line, as a click on it does. */
  public void choose(String text) {
    menu.orElseThrow().stream()
        .filter(line -> line.text().equals(text))
        .findFirst()
        .flatMap(Line::action)
        .orElseThrow()
        .run();
  }

  public Optional<GlobalShortcut> shortcut() {
    return shortcut;
  }

  public void press() {
    pressed.run();
  }

  /** Returns how often something was called. */
  public long count(Call call) {
    synchronized (calls) {
      return calls.stream().filter(call::equals).count();
    }
  }

  private void called(Call call) {
    if (Platform.isFxApplicationThread() == (call == Call.PREPARE)) {
      throw new AssertionError("wrong thread for " + call);
    }
    synchronized (calls) {
      if (calls.contains(Call.CLOSE)) {
        throw new AssertionError("closed before " + call);
      }
      calls.add(call);
    }
    before.accept(call);
    if (failing.contains(call)) {
      // What a missing symbol of a library leaves behind, which is no exception.
      throw new NoClassDefFoundError("made by the test");
    }
  }

  @Override
  public Place place() {
    return place;
  }

  @Override
  public boolean prepare() {
    called(Call.PREPARE);
    return hasPlace;
  }

  @Override
  public CompletableFuture<Void> showMenu(Menu shown) {
    // The item may be there, and be half made.
    menu = Optional.of(List.of());
    called(Call.SHOW_MENU);
    if (refusing) {
      return CompletableFuture.failedFuture(new NoClassDefFoundError("made by the test"));
    }
    menu = Optional.of(shown.lines());
    tooltip = shown.tooltip();
    return CompletableFuture.completedFuture(null);
  }

  @Override
  public void hideMenu() {
    called(Call.HIDE_MENU);
    menu = Optional.empty();
  }

  @Override
  public void setShortcut(GlobalShortcut keys, Runnable action) {
    called(Call.SET_SHORTCUT);
    shortcut = Optional.of(keys);
    pressed = action;
  }

  @Override
  public void removeShortcut() {
    called(Call.REMOVE_SHORTCUT);
    shortcut = Optional.empty();
    pressed = () -> {};
  }

  @Override
  public void bringToFront() {
    called(Call.BRING_TO_FRONT);
  }

  @Override
  public void close() {
    called(Call.CLOSE);
    menu = Optional.empty();
    shortcut = Optional.empty();
  }
}
