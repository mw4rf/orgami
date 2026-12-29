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
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Followed;
import orgami.app.theme.Icon;
import orgami.app.write.Concern;

/**
 * The banners above the panes, the latest first. Takes no room without any. Used on the JavaFX
 * Application Thread.
 */
public final class BannerBar extends VBox {
  private static final int MAX_SHOWN = 3;
  private static final Duration READING_TIME = Duration.seconds(8);

  /** A banner in the bar. */
  private final class Line extends HBox {
    private final Banner banner;
    private final Followed followed;

    Line(Banner banner) {
      this.banner = banner;
      this.followed = new Followed(banner.subject().concern());
      getStyleClass().addAll("banner", style(banner.tone()));
      setAccessibleRole(AccessibleRole.TEXT);
      setAccessibleText(
          Stream.of(banner.title(), banner.about(), banner.text())
              .filter(part -> !part.isEmpty())
              .collect(Collectors.joining(" ")));
      VBox texts = new VBox(label(banner.title(), "banner-title"));
      if (!banner.about().isEmpty()) {
        texts.getChildren().add(label(banner.about(), "banner-about"));
      }
      if (!banner.text().isEmpty()) {
        texts.getChildren().add(label(banner.text(), "banner-text"));
      }
      if (!banner.actions().isEmpty()) {
        FlowPane actions = new FlowPane();
        actions.getStyleClass().add("banner-actions");
        for (Banner.Action action : banner.actions()) {
          Button button = new Button(action.name());
          button.setOnAction(_ -> {
            remove(this);
            action.run().run();
          });
          actions.getChildren().add(button);
        }
        texts.getChildren().add(actions);
      }
      HBox.setHgrow(texts, Priority.ALWAYS);
      Button close = new Button();
      close.setGraphic(Icon.CLOSE.node());
      close.getStyleClass().add("icon-button");
      close.setAccessibleText(messages.text("banner.close"));
      close.setOnAction(_ -> remove(this));
      getChildren().addAll(texts, close);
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
      return isRefusal(this)
          && other.tone() == Banner.Tone.REFUSAL
          && !banner.actions().isEmpty()
          && !other.actions().isEmpty()
          && !other.subject().concern().entries().isEmpty()
          && followed.isOf(other.subject().concern());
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

  /**
   * Those that the user has not closed, the latest first. There are more than {@link #MAX_SHOWN}
   * only if all of them are kept: the first ones are shown, and the others wait.
   */
  private final List<Line> open = new ArrayList<>();

  private final Hyperlink more = new Hyperlink();
  private final HBox moreLine = new HBox(more);
  private final ReadOnlyObjectWrapper<List<Banner>> kept =
      new ReadOnlyObjectWrapper<>(this, "kept", List.of());
  private Runnable onMore = () -> {};

  public BannerBar(Messages messages) {
    this.messages = messages;
    getStyleClass().add("banner-bar");
    setMinHeight(USE_PREF_SIZE);
    moreLine.getStyleClass().add("banner-more");
    more.setMnemonicParsing(false);
    more.setOnAction(_ -> {
      more.setVisited(false);
      onMore.run();
    });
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
    open.removeIf(line -> line.isAbout(banner.subject()) || line.isAskedAgain(banner));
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
    if (banner.tone() == Banner.Tone.INFORMATION && open.contains(line)) {
      PauseTransition wait = new PauseTransition(READING_TIME);
      wait.setOnFinished(_ -> remove(line));
      wait.play();
    }
  }

  /** Returns the entries of what was refused, whether it is shown or not. */
  public List<Followed> followed() {
    return open.stream().filter(BannerBar::isRefusal).map(line -> line.followed).toList();
  }

  /**
   * Removes what was refused, now that a change was made that settles it.
   *
   * @param file the one that was changed; a refusal that is about no entry is about its file
   */
  public void clearSettled(Concern made, Optional<Path> file) {
    removeIf(line ->
        isRefusal(line)
            && line.followed.isSettledBy(made)
            && (!made.entries().isEmpty() || line.banner.subject().file().equals(file)));
  }

  /**
   * Removes what was refused for entries that a write has taken away.
   *
   * @param text what the file has since
   */
  public void clearGone(Path file, String text) {
    removeIf(line -> isRefusal(line) && line.followed.isGoneWith(file, text));
  }

  /** Removes a refusal that is said elsewhere. */
  public void withdraw(Concern refused) {
    removeIf(line -> isRefusal(line) && line.followed.isOf(refused));
  }

  private static boolean isRefusal(Line line) {
    return line.banner.tone() == Banner.Tone.REFUSAL;
  }

  /** Removes what a part of the application has said, as it is trying again. */
  public void clear(Banner.Subject.Kind kind) {
    removeIf(line -> line.banner.subject().kind() == kind);
  }

  /** Removes the banner of the reminders. */
  public void clearReminder() {
    clear(Banner.Subject.Kind.REMINDERS);
  }

  /** Returns what is shown, the latest first. */
  public List<Banner> banners() {
    return shown().stream().map(line -> line.banner).toList();
  }

  /** What was refused or is not certain and was not closed, shown or not, the latest first. */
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
        open.stream().map(line -> line.banner).filter(one -> one.tone().isKept()).toList();
    if (!now.equals(kept.get())) {
      kept.set(now);
    }
  }
}
