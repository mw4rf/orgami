package orgami.app.controls;

import java.nio.file.Path;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.theme.Icon;

/** The banners above the panes, the latest first. Takes no room without any. */
public final class BannerBar extends VBox {
  private static final int MAX_SHOWN = 3;
  private static final Duration READING_TIME = Duration.seconds(8);

  /** A banner in the bar. */
  private final class Line extends HBox {
    private final Banner banner;

    Line(Banner banner) {
      this.banner = banner;
      getStyleClass().addAll("banner", style(banner.tone()));
      setAccessibleRole(AccessibleRole.TEXT);
      setAccessibleText(banner.title() + " " + banner.text());
      VBox texts = new VBox(label(banner.title(), "banner-title"));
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
        case WARNING -> "banner-warning";
        case REFUSAL -> "banner-refusal";
      };
    }
  }

  private final Messages messages;

  public BannerBar(Messages messages) {
    this.messages = messages;
    getStyleClass().add("banner-bar");
    setMinHeight(USE_PREF_SIZE);
  }

  /**
   * Shows a banner in place of the one with the same title, if there is one. If there are too many,
   * that of the reminders goes, else the oldest. One of the reminders is not shown at all if there
   * is no room, nor later: it would come up when another one is closed, long after its time. The
   * status bar has their number.
   */
  public void show(Banner banner) {
    getChildren().removeIf(node -> ((Line) node).banner.title().equals(banner.title()));
    boolean full = getChildren().size() == MAX_SHOWN;
    if (full && banner.tone() == Banner.Tone.REMINDER) {
      return;
    }
    if (full) {
      clearReminder();
    }
    Line line = new Line(banner);
    getChildren().addFirst(line);
    if (getChildren().size() > MAX_SHOWN) {
      getChildren().removeLast();
    }
    if (banner.tone() == Banner.Tone.INFORMATION) {
      PauseTransition wait = new PauseTransition(READING_TIME);
      wait.setOnFinished(_ -> remove(line));
      wait.play();
    }
  }

  /** Removes what was refused for a file, now that something was written in it. */
  public void clearRefusals(Path file) {
    getChildren()
        .removeIf(node -> {
          Banner banner = ((Line) node).banner;
          return banner.tone() == Banner.Tone.REFUSAL
              && banner.file().filter(file::equals).isPresent();
        });
  }

  /** Removes the banner of the reminders. */
  public void clearReminder() {
    getChildren().removeIf(node -> ((Line) node).banner.tone() == Banner.Tone.REMINDER);
  }

  /** Returns what is shown, the latest first. */
  public List<Banner> banners() {
    return getChildren().stream().map(node -> ((Line) node).banner).toList();
  }

  private void remove(Line line) {
    getChildren().remove(line);
  }
}
