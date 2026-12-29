package orgami.app.links;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;

/**
 * What the links of a workspace can lead to, as the window needs it. It is made in the background
 * and only when it is asked for; of the files that have not changed since, nothing is read again.
 * Used on the JavaFX Application Thread.
 */
public final class WorkspaceLinks {
  private final Path home;

  /** The last index that was made. */
  private LinkIndex index = LinkIndex.EMPTY;

  /** An answer with the index that it was made with. */
  private record Answered<T>(LinkIndex index, T answer) {}

  /**
   * @param home what {@code ~} stands for in the path of a link
   */
  public WorkspaceLinks(Path home) {
    this.home = home;
  }

  /**
   * Asks something of the links of a state of the files.
   *
   * @param slot drops an earlier question of the same place of the window
   * @param work runs in the background
   */
  public <T> void ask(
      Background.Slot slot,
      WorkspaceContent content,
      Function<LinkResolver, T> work,
      Consumer<T> then,
      Consumer<Throwable> failed) {
    LinkIndex before = index;
    slot.submit(
        () -> {
          LinkIndex now =
              before.workspace() == content.index() ? before : before.update(content.index());
          return new Answered<>(now, work.apply(new LinkResolver(now, content.roots(), home)));
        },
        found -> {
          index = found.index();
          then.accept(found.answer());
        },
        failed);
  }
}
