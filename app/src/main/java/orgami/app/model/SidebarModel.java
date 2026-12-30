package orgami.app.model;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.SidebarItem.Area;
import orgami.app.model.SidebarItem.BadFolder;
import orgami.app.model.SidebarItem.Category;
import orgami.app.model.SidebarItem.Directory;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.NoteFolder;
import orgami.app.model.SidebarItem.NotesOf;
import orgami.app.model.SidebarItem.OrgFile;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarItem.View;
import orgami.app.session.FilesOnDisk;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.Facet;
import orgami.engine.index.WrittenPath;
import orgami.engine.notes.Note;
import orgami.engine.notes.NoteTree;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.SidebarPreferences.Group;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.Views;
import orgami.store.FileSnapshot;
import orgami.store.ScanProblem;

/** What the sidebar shows under the month: views, files, notes, categories and tags. Immutable. */
public record SidebarModel(List<SidebarItem> sections) {
  public static final SidebarModel EMPTY = new SidebarModel(List.of());

  public SidebarModel {
    sections = List.copyOf(sections);
  }

  /**
   * A line as it is drawn.
   *
   * @param selectionKey the key of a view
   * @param open whether the lines under it follow
   */
  public record Row(
      Key key,
      String label,
      String count,
      Optional<String> selectionKey,
      int depth,
      boolean expandable,
      boolean open) {
    /** Describes the kind only: names come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[" + key.getClass().getSimpleName() + ", depth=" + depth + "]";
    }
  }

  /**
   * Returns the lines that are in sight.
   *
   * @param toggled the identifiers of the groups that the user has closed, or opened if they are
   *     closed at first
   */
  public List<Row> rows(Set<String> toggled) {
    List<Row> rows = new ArrayList<>();
    sections.forEach(section -> add(section, 0, toggled, rows));
    return rows;
  }

  /** Returns the keys of all the lines, those of closed groups included. */
  public Set<Key> keys() {
    Set<Key> keys = new HashSet<>();
    Deque<SidebarItem> left = new ArrayDeque<>(sections);
    while (!left.isEmpty()) {
      SidebarItem item = left.removeFirst();
      keys.add(item.key());
      left.addAll(item.children());
    }
    return keys;
  }

  private static void add(SidebarItem item, int depth, Set<String> toggled, List<Row> rows) {
    boolean expandable = !item.children().isEmpty();
    boolean open = expandable && item.openAtFirst() != toggled.contains(item.key().id());
    rows.add(
        new Row(
            item.key(), item.label(), item.count(), item.selectionKey(), depth, expandable, open));
    if (open) {
      // Titles are no parents: what is under one starts at the margin.
      int under = item.key() instanceof Section ? 0 : depth + 1;
      item.children().forEach(child -> add(child, under, toggled, rows));
    }
  }

  /**
   * Evaluates every view to count its entries. Not on the JavaFX Application Thread. The files that
   * the user has pinned or opened are not in it yet; see {@link #with}.
   *
   * @param disk what was found on the disk for this state
   */
  public static SidebarModel of(
      SessionState state, FilesOnDisk disk, SidebarOrders orders, Messages messages) {
    Background.requireBackground();
    Maker maker = new Maker(state, disk, orders, messages);
    List<SidebarItem> sections = new ArrayList<>();
    for (Group group : state.preferences().ui().sidebar().groups()) {
      List<SidebarItem> items =
          switch (group) {
            case VIEWS -> maker.views();
            case FILES -> maker.files();
            case NOTES -> maker.notes();
            case CATEGORIES -> maker.categories();
            case TAGS -> maker.tags();
            case PINNED, RECENT -> List.of();
          };
      add(sections, Section.of(group), items, messages);
    }
    return new SidebarModel(sections);
  }

  /**
   * Returns this sidebar with the files that the user has pinned and those opened last, as far as
   * they are in the workspace. Nothing is read or evaluated for it.
   *
   * @param state the one that this sidebar was made of
   */
  public SidebarModel with(KeptPlaces places, SessionState state, Messages messages) {
    List<SidebarItem> all = new ArrayList<>();
    for (Group group : state.preferences().ui().sidebar().groups()) {
      Section section = Section.of(group);
      switch (group) {
        case PINNED ->
            add(all, section, items(places.pinned(), SidebarItem.Pinned::new, state), messages);
        case RECENT ->
            add(all, section, items(places.recent(), SidebarItem.Recent::new, state), messages);
        default -> sections.stream().filter(one -> one.key() == section).forEach(all::add);
      }
    }
    return new SidebarModel(all);
  }

  private static List<SidebarItem> items(
      List<KeptPlaces.Place> places, Function<KeptPlaces.Place, Key> key, SessionState state) {
    WorkspaceContent content = state.content();
    return places.stream()
        .filter(place -> content.files().containsKey(place.file()))
        .map(place -> new SidebarItem(key.apply(place), label(place, content), ""))
        .toList();
  }

  /** A note has the title that it has among the notes. */
  private static String label(KeptPlaces.Place place, WorkspaceContent content) {
    return Optional.of(place)
        .filter(one -> one.opening() == KeptPlaces.Opening.EDITOR)
        .flatMap(one -> content.outline(one.file()))
        .map(Notes::title)
        .orElseGet(() -> name(place.file()));
  }

  private static void add(
      List<SidebarItem> sections, Section section, List<SidebarItem> items, Messages messages) {
    if (!items.isEmpty()) {
      String title = messages.text("sidebar." + section.name().toLowerCase(Locale.ROOT));
      sections.add(new SidebarItem(section, title, "", true, items));
    }
  }

  private static String name(Path path) {
    return path.getFileName() == null ? path.toString() : path.getFileName().toString();
  }

  /** Returns how many entries a view lists; one in several groups or blocks counts once. */
  static int count(ViewPreferences view, SessionState state) {
    WorkspaceContent content = state.content();
    Set<EntryInfo> entries = Collections.newSetFromMap(new IdentityHashMap<>());
    new ViewEvaluator(state.preferences(), content.agenda())
        .evaluate(view, content.listedFiles(), state.today())
        .blocks()
        .forEach(block ->
            block.groups().forEach(group -> group.rows().forEach(row -> entries.add(row.entry()))));
    return entries.size();
  }

  /** An accented letter is with the plain one: "éclair" is before "zinc". */
  static final Comparator<String> BY_NAME =
      Comparator.comparing(SidebarModel::plain, String.CASE_INSENSITIVE_ORDER)
          .thenComparing(Comparator.naturalOrder());

  private static String plain(String name) {
    return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
  }

  private record Maker(
      SessionState state, FilesOnDisk disk, SidebarOrders orders, Messages messages) {
    private List<SidebarItem> views() {
      Preferences preferences = state.preferences();
      return Views.of(preferences).stream()
          .map(view ->
              new SidebarItem(
                  new View(view.name()),
                  ViewNames.of(view, preferences, messages),
                  messages.whole(count(view, state)),
                  view.key()))
          .toList();
    }

    /** The counts are those of the queries that the filters make. */
    private List<SidebarItem> categories() {
      List<SidebarItem> items = new ArrayList<>();
      state
          .content()
          .listed()
          .counts(Facet.CATEGORY)
          .forEach((name, count) ->
              items.add(new SidebarItem(new Category(name), name, messages.whole(count))));
      items.sort(Comparator.comparing(SidebarItem::label, BY_NAME));
      return items;
    }

    /** The tags that entries have, under the groups that they belong to. */
    private List<SidebarItem> tags() {
      return new TagTree(state, messages).items();
    }

    // --- Notes ---------------------------------------------------------------

    private List<SidebarItem> notes() {
      WorkspaceContent content = state.content();
      NotePreferences preferences = state.preferences().notes();
      List<Path> folders = Notes.folders(content.roots(), preferences);
      List<SidebarItem> items = new ArrayList<>();
      for (ScanProblem problem : content.problems()) {
        if (folders.stream().anyMatch(problem.path()::startsWith)) {
          items.add(bad(problem, Section.NOTES));
        }
      }
      switch (state.preferences().ui().sidebar().notes()) {
        case FLAT ->
            items.addAll(
                notes(
                    Notes.list(content.index(), content.roots(), preferences, content::isArchive)));
        case TREE -> {
          NoteTree tree =
              Notes.tree(
                  content.index(),
                  content.roots(),
                  preferences,
                  content::isArchive,
                  disk.noteFolders());
          tree.periods()
              .forEach((length, notes) ->
                  items.add(
                      new SidebarItem(
                          new NotesOf(length),
                          messages.text("sidebar.notes." + length.name().toLowerCase(Locale.ROOT)),
                          messages.whole(notes.size()),
                          false,
                          notes(notes))));
          if (tree.tops().size() == 1) {
            items.addAll(inside(tree.tops().getFirst()));
          } else {
            tree.tops().forEach(top -> items.add(folder(top, topName(top.path()), true)));
          }
        }
      }
      return items;
    }

    /**
     * @param notes in the order of their titles, without regard to letter case and accents
     */
    private List<SidebarItem> notes(List<Note> notes) {
      return orders.notes().files(notes, Note::file, disk.changed()).stream()
          .map(note -> new SidebarItem(new SidebarItem.Note(note.file()), note.title(), ""))
          .toList();
    }

    private SidebarItem folder(NoteTree.Folder folder, String name, boolean openAtFirst) {
      return new SidebarItem(
          new NoteFolder(folder.path()),
          name,
          messages.whole(folder.count()),
          openAtFirst,
          inside(folder));
    }

    private List<SidebarItem> inside(NoteTree.Folder folder) {
      return Stream.concat(
              orders.notes().folders(folder.folders()).stream()
                  .map(one -> folder(one, name(one.path()), false)),
              notes(folder.notes()).stream())
          .toList();
    }

    /** One of several folders of notes: as the preferences name it, in which folder if need be. */
    private String topName(Path folder) {
      List<Path> roots = state.content().roots();
      Path root = state.content().root(folder).orElse(folder);
      String inRoot = root.equals(folder) ? "" : WrittenPath.of(root.relativize(folder));
      return roots.size() == 1
          ? inRoot.isEmpty() ? name(root) : inRoot
          : inRoot.isEmpty() ? name(root) : name(root) + "/" + inRoot;
    }

    private static SidebarItem bad(ScanProblem problem, Section section) {
      return new SidebarItem(new BadFolder(problem.path(), section), name(problem.path()), "");
    }

    // --- Files ---------------------------------------------------------------

    private List<SidebarItem> files() {
      WorkspaceContent content = state.content();
      Map<WorkspacePreferences.Area, List<FileSnapshot>> byArea = new LinkedHashMap<>();
      state.preferences().workspace().areas().forEach(area -> byArea.put(area, new ArrayList<>()));
      Map<Path, List<FileSnapshot>> byRoot = new LinkedHashMap<>();
      content.roots().forEach(root -> byRoot.put(root, new ArrayList<>()));
      for (FileSnapshot file : content.files().values()) {
        content
            .area(file.path())
            .map(byArea::get)
            .orElseGet(() -> byRoot.get(content.root(file.path()).orElseThrow()))
            .add(file);
      }

      List<SidebarItem> items = new ArrayList<>();
      for (ScanProblem problem : content.problems()) {
        items.add(bad(problem, Section.FILES));
      }
      byArea.forEach((area, files) -> {
        if (!files.isEmpty()) {
          items.add(
              new SidebarItem(
                  new Area(area.name()),
                  area.name(),
                  "",
                  true,
                  tree(commonDirectory(files), files)));
        }
      });
      byRoot.forEach((root, files) -> {
        List<SidebarItem> tree = tree(root, files);
        if (byRoot.size() == 1) {
          items.addAll(tree);
        } else if (!files.isEmpty()) {
          items.add(new SidebarItem(new Directory(root), name(root), "", true, tree));
        }
      });
      return items;
    }

    /** Returns the directories, then the files, that are in a directory. */
    private List<SidebarItem> tree(Path directory, List<FileSnapshot> files) {
      SortedMap<String, List<FileSnapshot>> directories = new TreeMap<>(BY_NAME);
      List<FileSnapshot> here = new ArrayList<>();
      for (FileSnapshot file : files) {
        Path relative = directory.relativize(file.path());
        if (relative.getNameCount() > 1) {
          directories
              .computeIfAbsent(relative.getName(0).toString(), _ -> new ArrayList<>())
              .add(file);
        } else {
          here.add(file);
        }
      }
      here.sort(Comparator.comparing((FileSnapshot file) -> name(file.path()), BY_NAME));
      List<SidebarItem> items = new ArrayList<>();
      for (String name : orders.files().folders(List.copyOf(directories.keySet()))) {
        Path path = directory.resolve(name);
        items.add(
            new SidebarItem(
                new Directory(path), name, "", false, tree(path, directories.get(name))));
      }
      for (FileSnapshot file : orders.files().files(here, FileSnapshot::path, disk.changed())) {
        items.add(
            new SidebarItem(
                new OrgFile(file.path(), file.writable().isPresent()), name(file.path()), ""));
      }
      return items;
    }

    /** The name of an area says already what its only directory is. */
    private static Path commonDirectory(List<FileSnapshot> files) {
      Path common = files.getFirst().path().getParent();
      for (FileSnapshot file : files) {
        while (!file.path().startsWith(common)) {
          common = common.getParent();
        }
      }
      return common;
    }
  }

  /** Describes the size only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "SidebarModel[sections=" + sections.size() + "]";
  }
}
