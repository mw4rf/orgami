package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import orgami.app.command.CommandId;
import orgami.app.platform.SystemWakeUps;

/**
 * Files: the tables {@code [workspace]}, {@code [[workspace.area]]} and {@code [attach]}, and the
 * file of all the settings.
 */
final class FilesPages {
  private FilesPages() {}

  static List<Page> pages() {
    return List.of(folders(), settingsFile(), areas(), attachments());
  }

  private static Page folders() {
    var defaults = NONE.workspace();
    return Page.of(
        Category.FILES,
        "files/folders",
        Block.of(
            "read",
            // The default folder is never opened, so none is shown.
            Field.of("workspace.roots", new Field.Lines(true), List.of())
                .withOrg("org-directory", "org-agenda-files"),
            Field.lines("workspace.include", defaults.include()),
            Field.lines("workspace.exclude", defaults.exclude()),
            Field.lines("workspace.archives", defaults.archives()),
            Field.whole("workspace.max_file_size_kb", defaults.maxFileSizeKb())),
        Block.of(
            "changes",
            Field.flag("workspace.watch", defaults.watch())
                // Without effect where nothing is watched.
                .fitting((field, host) ->
                    SystemWakeUps.areOn(host.system())
                        ? field
                        : field.withHint("hint-none").asUnavailable())),
        Block.of(
            "looks",
            Field.whole("workspace.poll_seconds", defaults.pollSeconds()),
            Field.whole("workspace.verify_minutes", defaults.verifyMinutes())));
  }

  private static Page settingsFile() {
    return Page.of(
        Category.FILES,
        "files/settings-file",
        Block.of(
            "file",
            new CommandSection.Offered(
                List.of(
                    CommandId.EXPORT_SETTINGS,
                    CommandId.IMPORT_SETTINGS,
                    CommandId.RESTORE_SETTINGS))));
  }

  private static Page areas() {
    return Page.of(
        Category.FILES,
        "files/areas",
        Block.of(
            "areas",
            ItemList.Kind.of(
                    "area",
                    "workspace.area",
                    (item, _) -> text(item, "name"),
                    context ->
                        table(
                            "name",
                            context.messages().text("preferences.new.area"),
                            "paths",
                            List.of("**")),
                    Field.text("area.name", "").asRequired(),
                    Field.lines("area.paths", List.of()).asRequired(),
                    Field.flag("area.agenda", true))
                .withOrg("org-agenda-files")));
  }

  private static Page attachments() {
    return Page.of(
        Category.FILES,
        "files/attachments",
        Block.of(
            "files",
            Field.text("attach.directory", NONE.attach().directory()).withOrg("org-attach-id-dir"),
            Field.words("attach.open_extensions", List.of())));
  }
}
