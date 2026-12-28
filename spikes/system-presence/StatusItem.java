package presence;

import static java.lang.foreign.ValueLayout.ADDRESS;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** A menu-bar item with a menu. All calls on the JavaFX application thread. */
final class StatusItem {
  private static final double VARIABLE_LENGTH = -1;

  private final Map<Long, Runnable> actions = new HashMap<>();
  private final MemorySegment bar = ObjC.send(ObjC.classNamed("NSStatusBar"), "systemStatusBar");
  private final MemorySegment item;
  private final MemorySegment menu;
  private final MemorySegment target;

  StatusItem(Callbacks callbacks) {
    Callbacks.Channel clicks =
        callbacks.channel(sender -> actions.get(sender.address()).run());
    target =
        ObjC.newObject(
            "PresenceMenuTarget",
            new ObjC.Method(
                "choose:",
                Callbacks.stub(
                    Callbacks.ignoring(clicks.post(), MemorySegment.class, MemorySegment.class),
                    FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS)),
                "v@:@"));
    item = ObjC.retain(ObjC.send(bar, "statusItemWithLength:", VARIABLE_LENGTH));
    MemorySegment button = ObjC.send(item, "button");
    MemorySegment image =
        ObjC.send(
            ObjC.classNamed("NSImage"),
            "imageWithSystemSymbolName:accessibilityDescription:",
            ObjC.string("calendar"),
            ObjC.string("orgami"));
    ObjC.run(button, "setImage:", image);
    menu = ObjC.send(ObjC.classNamed("NSMenu"), "new");
    ObjC.run(menu, "setAutoenablesItems:", false);
    ObjC.run(item, "setMenu:", menu);
  }

  /** Adds an entry; without an action it is shown disabled. */
  void add(String title, Runnable action) {
    MemorySegment entry =
        ObjC.send(
            ObjC.send(ObjC.classNamed("NSMenuItem"), "alloc"),
            "initWithTitle:action:keyEquivalent:",
            ObjC.string(title),
            action == null ? ObjC.NIL : ObjC.selector("choose:"),
            ObjC.string(""));
    ObjC.run(entry, "setEnabled:", action != null);
    if (action != null) {
      ObjC.run(entry, "setTarget:", target);
      actions.put(entry.address(), action);
    }
    ObjC.run(menu, "addItem:", entry);
    ObjC.release(entry);
  }

  /** What the system says of the item, without anybody looking at the screen. */
  void describe() {
    MemorySegment button = ObjC.send(item, "button");
    MemorySegment window = ObjC.send(button, "window");
    Shell.log(
        "item: button=" + !ObjC.isNil(button)
            + " image=" + !ObjC.isNil(ObjC.send(button, "image"))
            + " visible=" + ObjC.flag(item, "isVisible")
            + " window=" + !ObjC.isNil(window));
    if (!ObjC.isNil(window)) {
      MemorySegment screen = ObjC.send(window, "screen");
      Shell.log(
          "item: frame=" + Arrays.toString(ObjC.rect(window, "frame"))
              + " screen="
              + (ObjC.isNil(screen) ? "nil" : Arrays.toString(ObjC.rect(screen, "frame")))
              + " occlusion=" + ObjC.number(window, "occlusionState"));
    }
    long count = ObjC.number(menu, "numberOfItems");
    for (long i = 0; i < count; i++) {
      MemorySegment entry = ObjC.send(menu, "itemAtIndex:", i);
      Shell.log(
          "item: menu[" + i + "]=" + ObjC.text(ObjC.send(entry, "title"))
              + " enabled=" + ObjC.flag(entry, "isEnabled"));
    }
  }

  /** Performs the action of an entry as a click does, without opening the menu. */
  void choose(long index) {
    ObjC.run(menu, "performActionForItemAtIndex:", index);
  }

  void remove() {
    ObjC.run(bar, "removeStatusItem:", item);
    ObjC.release(item);
    ObjC.release(menu);
  }
}
