package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import orgami.app.command.PaletteItem;
import orgami.app.command.PaletteItem.Kind;
import orgami.app.controls.CommandPalette;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.model.RecentEntries;
import orgami.app.model.WorkspaceNames;
import orgami.app.model.WorkspaceNames.Matches;
import orgami.app.model.WorkspaceNames.Named;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The files and the entries as lines of the command palette (plan/UI.md §4). While nothing is typed
 * they are the files opened last, then the entries.
 */
final class PaletteNames implements CommandPalette.Names {
  private static final Log LOG = Log.of(PaletteNames.class);

  private final Background.Slot slot;
  private final Messages messages;
  private final Supplier<SessionState> state;
  private final Consumer<Named> goTo;
  private final Supplier<List<Path>> files;
  private final RecentEntries entries;
  private final WorkspaceNames names;

  /**
   * @param files those opened last, the latest first
   * @param entries those opened last
   * @param names may be that of another palette
   * @param goTo goes to what is chosen, which may have changed since
   */
  PaletteNames(
      Background background,
      Messages messages,
      Supplier<SessionState> state,
      Supplier<List<Path>> files,
      RecentEntries entries,
      WorkspaceNames names,
      Consumer<Named> goTo) {
    this.slot = background.slot();
    this.messages = messages;
    this.state = state;
    this.files = files;
    this.entries = entries;
    this.names = names;
    this.goTo = goTo;
  }

  @Override
  public void find(String typed, List<Kind> wanted, Consumer<CommandPalette.Lines> found) {
    WorkspaceContent content = state.get().content();
    List<Path> latest = files.get();
    slot.submit(
        () -> {
          WorkspaceNames.Found all =
              typed.isBlank()
                  ? names.of(latest, entries.in(content), content)
                  : names.find(
                      typed, wanted.contains(Kind.FILE), wanted.contains(Kind.ENTRY), content);
          List<PaletteItem> lines = new ArrayList<>();
          int close = -1;
          for (Kind kind : wanted) {
            boolean ofFiles = kind == Kind.FILE;
            Matches matches = ofFiles ? all.files() : all.entries();
            close = close < 0 && matches.close() ? lines.size() : close;
            add(lines, kind, matches, ofFiles ? "count.more-files" : "count.more-entries", content);
          }
          return new CommandPalette.Lines(lines, close);
        },
        found,
        failure -> {
          LOG.error("Names could not be looked for: {0}", LogValue.type(failure));
          found.accept(CommandPalette.Lines.NONE);
        });
  }

  private void add(
      List<PaletteItem> lines, Kind kind, Matches matches, String count, WorkspaceContent content) {
    for (Named one : matches.best()) {
      String place = PlaceNames.place(one.file(), one.entry(), content);
      lines.add(
          PaletteItem.ofName(
              kind, one.name(), place.equals(one.name()) ? "" : place, () -> goTo.accept(one)));
    }
    if (matches.more() > 0) {
      lines.add(PaletteItem.ofMore(kind, messages.count(count, matches.more())));
    }
  }

  WorkspaceNames names() {
    return names;
  }

  @Override
  public void cancel() {
    slot.cancel();
  }
}
