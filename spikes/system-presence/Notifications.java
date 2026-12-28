package presence;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Notifications through UNUserNotificationCenter. */
final class Notifications {
  private static final long SOUND = 1 << 1;
  private static final long ALERT = 1 << 2;
  private static final long BANNER = 1 << 4;
  private static final String DID_RECEIVE =
      "userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:";
  private static final String WILL_PRESENT =
      "userNotificationCenter:willPresentNotification:withCompletionHandler:";

  private final MemorySegment center;
  private final MemorySegment delegate;
  private final MemorySegment settingsBlock;
  private final MemorySegment answerBlock;
  private final MemorySegment addedBlock;
  private final MemorySegment requestError = Arena.global().allocate(ADDRESS);
  private final MemorySegment addError = Arena.global().allocate(ADDRESS);
  private final Callbacks callbacks;
  private LongConsumer onStatus = status -> {};
  private Consumer<Boolean> onAnswer = granted -> {};

  /**
   * Whether the centre may be asked for: outside an application bundle it raises an Objective-C
   * exception, which ends the process. The identifier alone does not tell: bin/java of a runtime
   * has one of its own.
   */
  static boolean available() {
    MemorySegment bundle = ObjC.send(ObjC.classNamed("NSBundle"), "mainBundle");
    MemorySegment identifier = ObjC.send(bundle, "bundleIdentifier");
    Shell.log("notifications: bundle identifier=" + ObjC.text(identifier));
    return ObjC.text(ObjC.send(bundle, "bundlePath")).endsWith(".app") && !ObjC.isNil(identifier);
  }

  /** Installs the delegate. Call before the application has finished launching. */
  Notifications(Callbacks callbacks, Consumer<String> onClick) {
    this.callbacks = callbacks;
    center =
        ObjC.send(ObjC.classNamed("UNUserNotificationCenter"), "currentNotificationCenter");

    Callbacks.Channel responses = callbacks.channel(response -> onClick.accept(describe(response)));
    // (self, selector, center, response, completion block)
    MethodHandle queue =
        MethodHandles.dropArguments(responses.post(), 1, MemorySegment.class);
    MethodHandle complete =
        Callbacks.ignoring(Callbacks.callBlock(), MemorySegment.class);
    Class<?>[] first = {MemorySegment.class, MemorySegment.class, MemorySegment.class};
    FunctionDescriptor method =
        FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, Callbacks.BLOCK);
    MethodHandle received =
        Callbacks.ignoring(Callbacks.sequence(queue, complete), first);
    // Shown even when orgami is in front; answered without any Java code.
    MethodHandle present =
        Callbacks.ignoring(
            Callbacks.ignoring(Callbacks.callBlock(BANNER | SOUND), MemorySegment.class), first);
    delegate =
        ObjC.newObject(
            "PresenceNotificationDelegate",
            new ObjC.Method(DID_RECEIVE, Callbacks.stub(received, method), "v@:@@@?"),
            new ObjC.Method(WILL_PRESENT, Callbacks.stub(present, method), "v@:@@@?"));
    ObjC.run(center, "setDelegate:", delegate);

    Callbacks.Channel settings =
        callbacks.channel(s -> {
          long status = ObjC.number(s, "authorizationStatus");
          Shell.log(
              "notifications: authorization status=" + status + " ("
                  + switch ((int) status) {
                    case 0 -> "not determined";
                    case 1 -> "denied";
                    case 2 -> "authorized";
                    default -> "other";
                  }
                  + ") alert setting=" + ObjC.number(s, "alertSetting"));
          onStatus.accept(status);
        });
    settingsBlock =
        Callbacks.block(
            Callbacks.ignoring(settings.post(), MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));

    Callbacks.Channel answers =
        callbacks.channel(answer -> {
          boolean granted = ObjC.flag(answer, "boolValue");
          Shell.log("notifications: answer granted=" + granted + " error=" + error(requestError));
          onAnswer.accept(granted);
        });
    // (block, granted, error)
    MethodHandle answer =
        MethodHandles.guardWithTest(
            MethodHandles.identity(boolean.class),
            Callbacks.ignoring(answers.post(number(true)), boolean.class),
            Callbacks.ignoring(answers.post(number(false)), boolean.class));
    MethodHandle keep = Callbacks.ignoring(keepError(requestError), boolean.class);
    MethodHandle tell = MethodHandles.dropArguments(answer, 1, MemorySegment.class);
    answerBlock =
        Callbacks.block(
            Callbacks.ignoring(Callbacks.sequence(keep, tell), MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, ADDRESS));

    Callbacks.Channel added =
        callbacks.channel(x -> Shell.log("notifications: request added, error=" + error(addError)));
    MethodHandle done = Callbacks.ignoring(added.post(number(true)), MemorySegment.class);
    addedBlock =
        Callbacks.block(
            Callbacks.ignoring(
                Callbacks.sequence(keepError(addError), done), MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
  }

  /** Asks nothing of the user. */
  void readStatus(LongConsumer then) {
    onStatus = then;
    ObjC.run(center, "getNotificationSettingsWithCompletionHandler:", settingsBlock);
  }

  /** May make macOS show its permission question. */
  void requestPermission(Consumer<Boolean> then) {
    onAnswer = then;
    ObjC.run(
        center,
        "requestAuthorizationWithOptions:completionHandler:",
        ALERT | SOUND,
        answerBlock);
  }

  void post(String identifier, String title, String body, double seconds) {
    MemorySegment content = ObjC.send(ObjC.classNamed("UNMutableNotificationContent"), "new");
    ObjC.run(content, "setTitle:", ObjC.string(title));
    ObjC.run(content, "setBody:", ObjC.string(body));
    MemorySegment trigger =
        ObjC.send(
            ObjC.classNamed("UNTimeIntervalNotificationTrigger"),
            "triggerWithTimeInterval:repeats:",
            seconds,
            false);
    MemorySegment request =
        ObjC.send(
            ObjC.classNamed("UNNotificationRequest"),
            "requestWithIdentifier:content:trigger:",
            ObjC.string(identifier),
            content,
            trigger);
    ObjC.run(center, "addNotificationRequest:withCompletionHandler:", request, addedBlock);
    ObjC.release(content);
  }

  /** Calls the delegate as the system does, with a stand-in for the response. */
  void simulateClick() {
    boolean both =
        ObjC.flag(delegate, "respondsToSelector:", ObjC.selector(DID_RECEIVE))
            && ObjC.flag(delegate, "respondsToSelector:", ObjC.selector(WILL_PRESENT));
    boolean installed = ObjC.send(center, "delegate").address() == delegate.address();
    Shell.log("notifications: delegate installed=" + installed + " methods=" + both);
    Callbacks.Channel completed =
        callbacks.channel(x -> Shell.log("notifications: completion block called"));
    MemorySegment block =
        Callbacks.block(
            Callbacks.ignoring(completed.post(number(true)), MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS));
    ObjC.run(delegate, DID_RECEIVE, center, ObjC.string("synthetic"), block);
    Callbacks.Channel presented =
        callbacks.channel(x -> Shell.log("notifications: presentation options=" + ObjC.text(x)));
    MethodHandle expected =
        MethodHandles.guardWithTest(
            equalTo(BANNER | SOUND),
            Callbacks.ignoring(presented.post(ObjC.string("banner, sound")), long.class),
            Callbacks.ignoring(presented.post(ObjC.string("unexpected")), long.class));
    MemorySegment options =
        Callbacks.block(
            Callbacks.ignoring(expected, MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, java.lang.foreign.ValueLayout.JAVA_LONG));
    ObjC.run(delegate, WILL_PRESENT, center, ObjC.string("synthetic"), options);
  }

  void remove() {
    ObjC.run(center, "removeAllPendingNotificationRequests");
    ObjC.run(center, "removeAllDeliveredNotifications");
    ObjC.run(center, "setDelegate:", ObjC.NIL);
  }

  private static String describe(MemorySegment response) {
    if (!ObjC.flag(response, "respondsToSelector:", ObjC.selector("actionIdentifier"))) {
      return ObjC.text(response);
    }
    MemorySegment request = ObjC.send(ObjC.send(response, "notification"), "request");
    return ObjC.text(ObjC.send(request, "identifier"))
        + " " + ObjC.text(ObjC.send(response, "actionIdentifier"));
  }

  /** {@code (MemorySegment error) -> void}: retains the error, nil allowed, and stores it. */
  private static MethodHandle keepError(MemorySegment slot) {
    return MethodHandles.filterReturnValue(
        ObjC.runtime("objc_retain", FunctionDescriptor.of(ADDRESS, ADDRESS)),
        Callbacks.store(slot));
  }

  private static String error(MemorySegment slot) {
    MemorySegment error = slot.get(ADDRESS, 0);
    return ObjC.isNil(error)
        ? "none"
        : ObjC.text(ObjC.send(error, "domain")) + " " + ObjC.number(error, "code") + " "
            + ObjC.text(ObjC.send(error, "localizedDescription"));
  }

  private static MemorySegment number(boolean value) {
    return ObjC.send(ObjC.classNamed("NSNumber"), "numberWithLong:", value ? 1L : 0L);
  }

  /** {@code (long) -> boolean}, made of a comparison in native memory. */
  private static MethodHandle equalTo(long value) {
    MemorySegment cell = Arena.global().allocate(java.lang.foreign.ValueLayout.JAVA_LONG);
    cell.set(java.lang.foreign.ValueLayout.JAVA_LONG, 0, value);
    MethodHandle swap =
        java.lang.foreign.ValueLayout.JAVA_LONG
            .varHandle()
            .toMethodHandle(java.lang.invoke.VarHandle.AccessMode.COMPARE_AND_SET);
    // compareAndSet(cell, 0, x, value) succeeds only when x is the stored value.
    return MethodHandles.insertArguments(
        MethodHandles.insertArguments(swap, 3, value), 0, cell, 0L);
  }
}
