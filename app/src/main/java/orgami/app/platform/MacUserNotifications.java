package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.util.Optional;
import java.util.function.BiConsumer;
import orgami.app.platform.SystemNotifications.Note;

/**
 * {@code UNUserNotificationCenter}, by the Foreign Function and Memory API (DEC-033). Making one
 * calls nothing. Outside a bundle the center ends the process when it is asked for: {@link
 * MacNotifications} looks first.
 *
 * <p>No test runs this class nor those that it uses: they act on the screen of whoever runs them.
 */
@SuppressWarnings("restricted")
final class MacUserNotifications implements UserNotifications {
  /** {@code UNAuthorizationOptionSound | UNAuthorizationOptionAlert}. */
  private static final long SOUND_AND_ALERT = 1 << 1 | 1 << 2;

  /** {@code UNNotificationPresentationOption}: sound, list and banner. */
  private static final long SHOWN = 1 << 1 | 1 << 3 | 1 << 4;

  private static final String ANSWERED =
      "userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:";
  private static final String PRESENTED =
      "userNotificationCenter:willPresentNotification:withCompletionHandler:";

  /** How long the system may take where it asks nobody. */
  private static final Duration LONGEST_ANSWER = Duration.ofSeconds(10);

  /**
   * What is made once and stays: native code may call it at any time.
   *
   * @param settings holds the settings that were asked for
   * @param readSettings the block that is given them
   * @param answered signalled when the user has answered
   * @param tellAnswer the block that is told of the answer
   * @param error holds why a notification was not taken, nil if it was
   * @param tellTaken the block that is given that
   */
  private record Parts(
      MemorySegment center,
      MacSlot settings,
      MemorySegment readSettings,
      MacSemaphore answered,
      MemorySegment tellAnswer,
      MacSlot error,
      MemorySegment tellTaken) {
    static Parts make() {
      MacRuntime.framework("UserNotifications");
      MemorySegment center =
          MacRuntime.inPool(() ->
              MacRuntime.retain(
                  MacRuntime.present(
                      MacRuntime.send(
                          MacRuntime.classNamed("UNUserNotificationCenter"),
                          "currentNotificationCenter"),
                      "a center")));
      MacSlot settings = new MacSlot();
      MacSemaphore answered = new MacSemaphore();
      MacSlot error = new MacSlot();
      return new Parts(
          center,
          settings,
          storing(settings, "v16@?0@\"UNNotificationSettings\"8"),
          answered,
          MacBlocks.newBlock(
              MethodHandles.dropArguments(
                  answered.signalling(),
                  0,
                  MemorySegment.class,
                  boolean.class,
                  MemorySegment.class),
              FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, ADDRESS),
              "v20@?0B8@\"NSError\"12"),
          error,
          storing(error, "v16@?0@\"NSError\"8"));
    }

    private static MemorySegment storing(MacSlot slot, String signature) {
      return MacBlocks.newBlock(
          MethodHandles.dropArguments(slot.storing(), 0, MemorySegment.class),
          FunctionDescriptor.ofVoid(ADDRESS, ADDRESS),
          signature);
    }
  }

  /** Null until the center is needed. */
  private Parts parts;

  /** Told of what the user does with a notification; nil until that is watched. */
  private MemorySegment delegate = MacRuntime.NIL;

  private volatile BiConsumer<String, String> action = (_, _) -> {};

  private Parts parts() {
    if (parts == null) {
      parts = Parts.make();
    }
    return parts;
  }

  // --- The bundle ------------------------------------------------------------

  @Override
  public Optional<String> bundlePath() {
    return bundle("bundlePath");
  }

  @Override
  public Optional<String> bundleIdentifier() {
    return bundle("bundleIdentifier");
  }

  private static Optional<String> bundle(String what) {
    return MacRuntime.inPool(() ->
        MacRuntime.text(
            MacRuntime.send(
                MacRuntime.present(
                    MacRuntime.send(MacRuntime.classNamed("NSBundle"), "mainBundle"), "a bundle"),
                what)));
  }

  // --- Permission ------------------------------------------------------------

  @Override
  public long status() {
    Parts made = parts();
    made.settings().clear();
    MacRuntime.run(
        made.center(), "getNotificationSettingsWithCompletionHandler:", made.readSettings());
    MemorySegment settings =
        MacRuntime.present(
            made.settings().await(LONGEST_ANSWER).orElse(MacRuntime.NIL), "the settings");
    try {
      return MacRuntime.number(settings, "authorizationStatus");
    } finally {
      MacSlot.release(settings);
    }
  }

  @Override
  public boolean ask(Duration limit) {
    Parts made = parts();
    // That of a question that was answered after its time.
    made.answered().drain();
    MacRuntime.run(
        made.center(),
        "requestAuthorizationWithOptions:completionHandler:",
        SOUND_AND_ALERT,
        made.tellAnswer());
    return made.answered().await(limit);
  }

  // --- What the user does ----------------------------------------------------

  @Override
  public void watch(BiConsumer<String, String> answered) {
    action = answered;
    if (MacRuntime.isNil(delegate)) {
      delegate = newDelegate();
    }
    MacRuntime.run(parts().center(), "setDelegate:", delegate);
  }

  /** Both methods answer the system without any Java code: see {@link MacCallbacks}. */
  private MemorySegment newDelegate() {
    Class<?>[] selfAndSelectorAndCenter = {
      MemorySegment.class, MemorySegment.class, MemorySegment.class
    };
    // The response and the block that says that it was dealt with.
    MethodHandle queue =
        MethodHandles.dropArguments(new MacCallbacks().to(this::answered), 1, MemorySegment.class);
    MethodHandle complete =
        MethodHandles.dropArguments(MacBlocks.calling(), 0, MemorySegment.class);
    // The notification and the block that is given how to show it, though orgami is in front.
    MethodHandle show =
        MethodHandles.dropArguments(MacBlocks.calling(SHOWN), 0, MemorySegment.class);
    return MacRuntime.newReceiver(
        "OrgamiNotificationDelegate",
        method(
            ANSWERED,
            MethodHandles.dropArguments(
                MethodHandles.foldArguments(complete, queue), 0, selfAndSelectorAndCenter)),
        method(PRESENTED, MethodHandles.dropArguments(show, 0, selfAndSelectorAndCenter)));
  }

  private static MacRuntime.Method method(String name, MethodHandle code) {
    return new MacRuntime.Method(
        name,
        MacRuntime.stub(
            code,
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, MacBlocks.RECEIVED)),
        "v@:@@@?");
  }

  private void answered(MemorySegment response) {
    MemorySegment request = MacRuntime.send(MacRuntime.send(response, "notification"), "request");
    action.accept(
        MacRuntime.text(MacRuntime.send(response, "actionIdentifier")).orElse(""),
        MacRuntime.text(MacRuntime.send(request, "identifier")).orElse(""));
  }

  // --- Notifications ---------------------------------------------------------

  @Override
  public boolean post(Note note) {
    Parts made = parts();
    made.error().clear();
    MacRuntime.inPool(() -> {
      MemorySegment content =
          MacRuntime.send(MacRuntime.classNamed("UNMutableNotificationContent"), "new");
      try {
        MacRuntime.run(content, "setTitle:", MacRuntime.string(note.title()));
        MacRuntime.run(content, "setBody:", MacRuntime.string(note.body()));
        if (note.sound()) {
          MacRuntime.run(
              content,
              "setSound:",
              MacRuntime.send(MacRuntime.classNamed("UNNotificationSound"), "defaultSound"));
        }
        // Without a trigger it is shown at once.
        MemorySegment request =
            MacRuntime.present(
                MacRuntime.send(
                    MacRuntime.classNamed("UNNotificationRequest"),
                    "requestWithIdentifier:content:trigger:",
                    MacRuntime.string(note.key()),
                    content,
                    MacRuntime.NIL),
                "a request");
        MacRuntime.run(
            made.center(),
            "addNotificationRequest:withCompletionHandler:",
            request,
            made.tellTaken());
      } finally {
        MacRuntime.release(content);
      }
      return null;
    });
    Optional<MemorySegment> error = made.error().await(LONGEST_ANSWER);
    error.ifPresent(MacSlot::release);
    return error.filter(MacRuntime::isNil).isPresent();
  }

  @Override
  public void remove(String key) {
    MacRuntime.inPool(() -> {
      MemorySegment keys =
          MacRuntime.send(
              MacRuntime.classNamed("NSArray"), "arrayWithObject:", MacRuntime.string(key));
      MacRuntime.run(parts().center(), "removeDeliveredNotificationsWithIdentifiers:", keys);
      return null;
    });
  }

  @Override
  public void removeAll() {
    MacRuntime.run(parts().center(), "removeAllDeliveredNotifications");
  }

  @Override
  public void close() {
    action = (_, _) -> {};
    if (!MacRuntime.isNil(delegate)) {
      MacRuntime.run(parts().center(), "setDelegate:", MacRuntime.NIL);
    }
  }
}
