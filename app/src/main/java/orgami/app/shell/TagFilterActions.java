package orgami.app.shell;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.model.SidebarItem.Tag;
import orgami.app.model.TagFilter;
import orgami.app.model.TagFilter.Step;

/**
 * What changes the tags of the filter: the lines of the sidebar with their menus, the commands, and
 * the new names that tags are given. Used on the JavaFX Application Thread.
 */
final class TagFilterActions {
  static final List<CommandId> ALL =
      List.of(CommandId.ONLY_TAG, CommandId.ADD_TAG, CommandId.LEAVE_OUT_TAG);

  private final Messages messages;
  private final Supplier<TagFilter> filter;
  private final Consumer<TagFilter> narrow;

  /** The tags that were given a new name, in both directions: Undo gives the old one back. */
  private final Map<String, String> names = new HashMap<>();

  /**
   * @param narrow shows the list with another filter
   */
  TagFilterActions(
      Commands commands,
      Messages messages,
      SidebarView sidebar,
      Supplier<TagFilter> filter,
      Consumer<TagFilter> narrow) {
    this.messages = messages;
    this.filter = filter;
    this.narrow = narrow;
    sidebar.setOnTag(this::take);
    BooleanBinding onTag =
        Bindings.createBooleanBinding(
            () -> sidebar.currentProperty().get().filter(Tag.class::isInstance).isPresent(),
            sidebar.currentProperty());
    for (Step step : Step.values()) {
      commands.on(
          ALL.get(step.ordinal()),
          () -> {
            if (sidebar.currentProperty().get().orElse(null) instanceof Tag(String tag, _)) {
              take(tag, step);
            }
          },
          onTag,
          messages.text("palette.reason.no-tag-line"));
    }
  }

  private void take(String tag, Step step) {
    narrow.accept(filter.get().after(step, tag));
  }

  /** Makes the lines of the menu of a tag. */
  List<MenuItem> menu(String tag) {
    TagFilter now = filter.get();
    MenuItem alone = item("sidebar.tag.only", tag, Step.ALONE);
    alone.setDisable(now.isAlone(tag));
    return List.of(
        alone,
        item(now.tags().contains(tag) ? "sidebar.tag.remove" : "sidebar.tag.add", tag, Step.ADD),
        item(
            now.without().contains(tag) ? "sidebar.tag.take-back" : "sidebar.tag.leave-out",
            tag,
            Step.LEAVE_OUT));
  }

  private MenuItem item(String key, String tag, Step step) {
    MenuItem item = new MenuItem(messages.text(key));
    item.setMnemonicParsing(false);
    item.setOnAction(_ -> take(tag, step));
    return item;
  }

  /** Makes the menu of the title of the tags. */
  ContextMenu choice() {
    boolean any = filter.get().any();
    return ChoiceButton.menu(
        List.of(
            new Choice(
                messages.text("sidebar.tags.all"),
                !any,
                () -> narrow.accept(filter.get().matching(false))),
            new Choice(
                messages.text("sidebar.tags.any"),
                any,
                () -> narrow.accept(filter.get().matching(true)))));
  }

  /**
   * Takes note of a new name that is about to be written: the sidebar may know the files before
   * {@link #follow} is called.
   */
  void expect(String tag, String name) {
    names.put(tag, name);
    names.put(name, tag);
  }

  /**
   * Follows a tag that was changed everywhere; some file that cannot be written may still have it.
   *
   * @param name the new name; none if the tag was removed
   * @return the filter with that
   */
  TagFilter follow(String tag, Optional<String> name) {
    return filter.get().with(one -> one.equals(tag) ? name : Optional.of(one));
  }

  /**
   * Returns the filter without the tags that no line has any more, which could not be taken off it.
   *
   * @param there the tags of the sidebar
   */
  TagFilter known(Set<String> there) {
    return filter
        .get()
        .with(tag ->
            there.contains(tag)
                ? Optional.of(tag)
                : Optional.ofNullable(names.get(tag)).filter(there::contains));
  }
}
