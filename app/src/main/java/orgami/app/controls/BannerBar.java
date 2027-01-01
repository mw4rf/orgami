package orgami.app.controls;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Side;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Followed;
import orgami.app.theme.Icon;
import orgami.app.write.Concern;
import orgami.engine.index.EntryInfo;

/**
 * The banners above the panes, the latest first. Takes no room without any. Used on the JavaFX
 * Application Thread.
 */
public final class BannerBar extends VBox {
  private static final int MAX_SHOWN = 3;
  private static final Duration READING_TIME = Duration.seconds(8);

  /** What a banner says of one change: all of it, or one of its parts. */
  private record Notice(Banner banner, Followed followed) {
    Notice(Banner banner) {
      this(banner, new Followed(banner.subject().concern()));
    }

    boolean isRefusal() {
      return banner.tone() == Banner.Tone.REFUSAL;
    }

    boolean isAbout(Banner.Subject other) {
      Banner.Subject own = banner.subject();
      return own.kind() == other.kind()
          && own.file().equals(other.file())
          && own.detail().equals(other.detail())
          && followed.isOf(other.concern());
    }

    /**
     * Whether the other one offers to do the same as this one, with what was asked last. There is
     * one such offer for a change of an entry, also if the reasons differ: two could write
     * different things.
     */
    boolean isAskedAgain(Banner other) {
      return isRefusal()
          && other.tone() == Banner.Tone.REFUSAL
          && !banner.actions().isEmpty()
          && !other.actions().isEmpty()
          && !other.subject().concern().entries().isEmpty()
          && followed.isOf(other.subject().concern());
    }
  }

  /** A banner in the bar. */
  private final class Line extends HBox {
    private final Banner banner;

    /** The banner itself, or its parts that are left. */
    private final List<Notice> notices;

    private final Label text;

    /** What takes it away once it is read; null if it stays. */
    private PauseTransition wait;

    Line(Banner banner) {
      this.banner = banner;
      this.notices =
          each(banner).stream().map(Notice::new).collect(Collectors.toCollection(ArrayList::new));
      this.text = label(banner.text(), "banner-text");
      getStyleClass().addAll("banner", style(banner.tone()));
      setAccessibleRole(AccessibleRole.TEXT);
      VBox texts = new VBox(label(banner.title(), "banner-title"));
      if (!banner.about().isEmpty()) {
        texts.getChildren().add(label(banner.about(), "banner-about"));
      }
      if (!banner.text().isEmpty() || banner.parts().isPresent()) {
        texts.getChildren().add(text);
      }
      describe();
      if (!banner.actions().isEmpty()) {
        WordFlow actions = new WordFlow();
        actions.getStyleClass().add("banner-actions");
        for (Banner.Action action : banner.actions()) {
          Button button = new Button(action.name());
          button.setOnAction(_ -> {
            if (action.choices().isEmpty()) {
              perform(action);
            } else {
              ChoiceButton.menu(
                      action.choices().stream()
                          .map(choice ->
                              new ChoiceButton.Choice(choice.name(), false, () -> perform(choice)))
                          .toList())
                  .show(button, Side.BOTTOM, 0, 0);
            }
          });
          actions.getChildren().add(button);
        }
        texts.getChildren().add(actions);
      }
      HBox.setHgrow(texts, Priority.ALWAYS);
      Button close = new Button();
      close.setGraphic(Icon.CLOSE.node());
      close.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      close.setMinHeight(Button.USE_PREF_SIZE);
      close.setAccessibleText(messages.text("banner.close"));
      close.setOnAction(_ -> remove(this));
      getChildren().addAll(texts, close);
    }

    private void perform(Banner.Action action) {
      if (!action.stays()) {
        remove(this);
      }
      action.run().run();
    }

    /** Says what there is to say of the parts that are left. */
    private void describe() {
      banner
          .parts()
          .ifPresent(parts ->
              text.setText(parts.text().apply(notices.stream().map(Notice::banner).toList())));
      setAccessibleText(
          Stream.of(banner.title(), banner.about(), text.getText())
              .filter(part -> !part.isEmpty())
              .collect(Collectors.joining(" ")));
    }

    /** Forgets some of what it says; returns whether that was all. */
    boolean forget(Predicate<Notice> condition) {
      if (notices.removeIf(condition) && !notices.isEmpty()) {
        describe();
      }
      return notices.isEmpty();
    }

    private static Label label(String text, String styleClass) {
      Label label = new Label(text);
      label.setWrapText(true);
      // Else a text of several lines gives way to the panes and is cut.
      label.setMinHeight(USE_PREF_SIZE);
      label.getStyleClass().add(styleClass);
      return label;
    }

    private static String style(Banner.Tone tone) {
      return switch (tone) {
        case INFORMATION, REMINDER -> "banner-information";
        case WARNING, UNCONFIRMED -> "banner-warning";
        case REFUSAL -> "banner-refusal";
      };
    }
  }

  private final Messages messages;

  /** How long an information stays; zero until it is closed. */
  private Duration readingTime;

  /**
   * Those that the user has not closed, the latest first. There are more than {@link #MAX_SHOWN}
   * only if all of them are kept: the first ones are shown, and the others wait.
   */
  private final List<Line> open = new ArrayList<>();

  private final Hyperlink more = new Hyperlink();
  private final HBox moreLine = new HBox(more);
  private final ReadOnlyObjectWrapper<List<Banner>> kept =
      new ReadOnlyObjectWrapper<>(this, "kept", List.of());
  private final ReadOnlyObjectWrapper<List<Banner>> inSight =
      new ReadOnlyObjectWrapper<>(this, "banners", List.of());
  private Runnable onMore = () -> {};

  public BannerBar(Messages messages) {
    this(messages, READING_TIME);
  }

  /**
   * @param readingTime how long an information stays
   */
  BannerBar(Messages messages, Duration readingTime) {
    this.messages = messages;
    this.readingTime = readingTime;
    getStyleClass().add("banner-bar");
    setMinHeight(USE_PREF_SIZE);
    moreLine.getStyleClass().add("banner-more");
    more.setMnemonicParsing(false);
    more.setOnAction(_ -> {
      more.setVisited(false);
      onMore.run();
    });
  }

  /**
   * Sets how long an information stays, also for those that are shown, which stay as long again.
   *
   * @param time zero until the user closes it
   */
  public void setReadingTime(Duration time) {
    if (!time.equals(readingTime)) {
      readingTime = time;
      open.forEach(this::beginWaiting);
    }
  }

  /** What a click on the number of those without a place does. */
  public void setOnMore(Runnable action) {
    onMore = action;
  }

  /**
   * Shows a banner in place of the one about the same, or that offers the same, if there is one. If
   * there are too many, the one of the least {@link Banner.Tone} goes for good, the oldest of them,
   * be it the new one. One that is kept never goes: if there are too many of these, the oldest wait
   * until there is a place, and a last line has their number.
   *
   * <p>So the reminders take no other place, nor come up later, long after their time: the status
   * bar has their number.
   */
  public void show(Banner banner) {
    for (Banner one : each(banner)) {
      open.removeIf(
          line -> line.forget(notice -> notice.isAbout(one.subject()) || notice.isAskedAgain(one)));
    }
    Line line = new Line(banner);
    open.addFirst(line);
    while (open.size() > MAX_SHOWN) {
      // The first of equals: from the oldest.
      Line least =
          open.reversed().stream()
              .min(Comparator.comparing(one -> one.banner.tone()))
              .orElseThrow();
      if (least.banner.tone().isKept()) {
        break;
      }
      open.remove(least);
    }
    update();
    if (open.contains(line)) {
      beginWaiting(line);
    }
  }

  private void beginWaiting(Line line) {
    if (line.wait != null) {
      line.wait.stop();
      line.wait = null;
    }
    if (line.banner.tone() == Banner.Tone.INFORMATION && readingTime.greaterThan(Duration.ZERO)) {
      PauseTransition wait = new PauseTransition(readingTime);
      wait.setOnFinished(_ -> leave(line, wait));
      line.wait = wait;
      wait.play();
    }
  }

  /**
   * Takes away what was there to be read, unless the user is on it: then it stays as long again.
   */
  private void leave(Line line, PauseTransition wait) {
    if (!open.contains(line)) {
      return;
    }
    if (line.isHover() || line.isFocusWithin()) {
      wait.playFromStart();
    } else {
      remove(line);
    }
  }

  private static List<Banner> each(Banner banner) {
    return banner.parts().map(Banner.Parts::each).orElseGet(() -> List.of(banner));
  }

  /** Returns the entries of what was refused, whether it is shown or not. */
  public List<Followed> followed() {
    return open.stream()
        .flatMap(line -> line.notices.stream())
        .filter(Notice::isRefusal)
        .map(Notice::followed)
        .toList();
  }

  /** Returns the entries that a banner of several is still about, each as it was found last. */
  public List<EntryInfo> entries(Banner.Subject subject) {
    return open.stream()
        .filter(line -> line.banner.subject() == subject)
        .flatMap(line -> line.notices.stream())
        .flatMap(notice -> notice.followed().entries().stream())
        .map(Followed.One::now)
        .toList();
  }

  /** Does what one of the {@link #keptProperty} offers, as its button in the bar would. */
  public void perform(Banner one, Banner.Action action) {
    if (!action.stays()) {
      forget(notice -> notice.banner() == one);
    }
    action.run().run();
  }

  /**
   * Removes what was refused, now that a change was made that settles it.
   *
   * @param file the one that was changed; a refusal that is about no entry is about its file
   */
  public void clearSettled(Concern made, Optional<Path> file) {
    forget(notice ->
        notice.isRefusal()
            && notice.followed().isSettledBy(made)
            && (!made.entries().isEmpty() || notice.banner().subject().file().equals(file)));
  }

  /**
   * Removes what was refused for entries that a write has taken away.
   *
   * @param text what the file has since
   */
  public void clearGone(Path file, String text) {
    forget(notice -> notice.isRefusal() && notice.followed().isGoneWith(file, text));
  }

  /** Removes a refusal that is said elsewhere. */
  public void withdraw(Concern refused) {
    forget(notice -> notice.isRefusal() && notice.followed().isOf(refused));
  }

  /** Removes what a part of the application has said, as it is trying again. */
  public void clear(Banner.Subject.Kind kind) {
    removeIf(line -> line.banner.subject().kind() == kind);
  }

  /** Removes the one that is about this, which is now said better. */
  public void clear(Banner.Subject subject) {
    removeIf(line -> line.banner.subject().equals(subject));
  }

  /** Removes those that offer this, which leads nowhere any more. */
  public void clearOffering(Banner.Action action) {
    removeIf(line -> line.banner.actions().contains(action));
  }

  /** Removes the banner of the reminders. */
  public void clearReminder() {
    clear(Banner.Subject.Kind.REMINDERS);
  }

  /** Returns what is shown, the latest first. */
  public List<Banner> banners() {
    return shown().stream().map(line -> line.banner).toList();
  }

  /** Follows {@link #banners}. */
  public ReadOnlyObjectProperty<List<Banner>> bannersProperty() {
    return inSight.getReadOnlyProperty();
  }

  /**
   * What was refused or is not certain and was not closed, shown or not, the latest first. A banner
   * of several entries is there as its parts.
   */
  public ReadOnlyObjectProperty<List<Banner>> keptProperty() {
    return kept.getReadOnlyProperty();
  }

  private List<Line> shown() {
    return open.subList(0, Math.min(open.size(), MAX_SHOWN));
  }

  private void remove(Line line) {
    if (open.remove(line)) {
      update();
    }
  }

  private void forget(Predicate<Notice> condition) {
    open.removeIf(line -> line.forget(condition));
    update();
  }

  private void removeIf(Predicate<Line> condition) {
    if (open.removeIf(condition)) {
      update();
    }
  }

  /** Those that stay are not touched, so that one of their buttons keeps the focus. */
  private void update() {
    List<Node> wanted = new ArrayList<>(shown());
    int waiting = open.size() - wanted.size();
    if (waiting > 0) {
      more.setText(messages.count("banner.more", waiting));
      wanted.add(moreLine);
    }
    getChildren().retainAll(wanted);
    for (int i = 0; i < wanted.size(); i++) {
      if (i == getChildren().size() || getChildren().get(i) != wanted.get(i)) {
        getChildren().add(i, wanted.get(i));
      }
    }
    List<Banner> now =
        open.stream()
            .flatMap(line -> line.notices.stream())
            .map(Notice::banner)
            .filter(one -> one.tone().isKept())
            .toList();
    if (!now.equals(kept.get())) {
      kept.set(now);
    }
    List<Banner> there = banners();
    if (!there.equals(inSight.get())) {
      inSight.set(there);
    }
  }
}
