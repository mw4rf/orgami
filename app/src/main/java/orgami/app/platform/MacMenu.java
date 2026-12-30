package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import orgami.app.platform.SystemPresence.Line;

/** An {@code NSStatusItem} with its menu. Used on the main thread, that of JavaFX. */
final class MacMenu {
  /** {@code NSVariableStatusItemLength}. */
  private static final double VARIABLE_LENGTH = -1;

  private static final String CHOOSE = "choose:";
  private static final String NAME = "orgami";

  /** Told when a line is chosen. It is there as long as the process. */
  private final MemorySegment target;

  /** What each line does, by the address of its {@code NSMenuItem}. */
  private Map<Long, Runnable> actions = Map.of();

  /** Nil while there is none. */
  private MemorySegment item = MacRuntime.NIL;

  private MemorySegment menu = MacRuntime.NIL;

  MacMenu(MacCallbacks callbacks) {
    target =
        MacRuntime.newReceiver(
            "OrgamiMenuTarget",
            MacRuntime.Method.ofObject(
                CHOOSE,
                MacRuntime.stub(
                    MethodHandles.dropArguments(
                        callbacks.to(this::choose), 0, MemorySegment.class, MemorySegment.class),
                    FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS))));
  }

  /** The line may be gone since: the array keeps its object, so no other one has its address. */
  private void choose(MemorySegment line) {
    Runnable action = actions.get(line.address());
    if (action != null) {
      action.run();
    }
  }

  void show(List<Line> lines) {
    if (MacRuntime.isNil(menu)) {
      menu = MacRuntime.present(MacRuntime.send(MacRuntime.classNamed("NSMenu"), "new"), "a menu");
      MacRuntime.run(menu, "setAutoenablesItems:", false);
    }
    MacRuntime.run(menu, "removeAllItems");
    actions = Map.of();
    Map<Long, Runnable> added = new HashMap<>();
    for (Line line : lines) {
      add(line, added);
    }
    actions = added;
    if (MacRuntime.isNil(item)) {
      install();
    }
  }

  private void install() {
    item =
        MacRuntime.retain(
            MacRuntime.present(
                MacRuntime.send(bar(), "statusItemWithLength:", VARIABLE_LENGTH), "an item"));
    MemorySegment button = MacRuntime.present(MacRuntime.send(item, "button"), "a button");
    MemorySegment image =
        MacRuntime.send(
            MacRuntime.classNamed("NSImage"),
            "imageWithSystemSymbolName:accessibilityDescription:",
            MacRuntime.string("calendar"),
            MacRuntime.string(NAME));
    if (MacRuntime.isNil(image)) {
      // Without either the item would be there and not be seen.
      MacRuntime.run(button, "setTitle:", MacRuntime.string(NAME));
    } else {
      MacRuntime.run(button, "setImage:", image);
    }
    MacRuntime.run(item, "setMenu:", menu);
  }

  private void add(Line line, Map<Long, Runnable> added) {
    if (line.text().isEmpty()) {
      MacRuntime.run(
          menu,
          "addItem:",
          MacRuntime.present(
              MacRuntime.send(MacRuntime.classNamed("NSMenuItem"), "separatorItem"), "a line"));
      return;
    }
    boolean enabled = line.action().isPresent();
    MemorySegment entry =
        MacRuntime.present(
            MacRuntime.send(
                MacRuntime.send(MacRuntime.classNamed("NSMenuItem"), "alloc"),
                "initWithTitle:action:keyEquivalent:",
                MacRuntime.string(line.text()),
                enabled ? MacRuntime.selector(CHOOSE) : MacRuntime.NIL,
                MacRuntime.string("")),
            "a line");
    MacRuntime.run(entry, "setEnabled:", enabled);
    if (enabled) {
      MacRuntime.run(entry, "setTarget:", target);
      added.put(entry.address(), line.action().get());
    }
    MacRuntime.run(menu, "addItem:", entry);
    MacRuntime.release(entry);
  }

  void hide() {
    actions = Map.of();
    if (!MacRuntime.isNil(item)) {
      MemorySegment gone = item;
      item = MacRuntime.NIL;
      MacRuntime.run(bar(), "removeStatusItem:", gone);
      MacRuntime.release(gone);
    }
  }

  private static MemorySegment bar() {
    return MacRuntime.send(MacRuntime.classNamed("NSStatusBar"), "systemStatusBar");
  }
}
