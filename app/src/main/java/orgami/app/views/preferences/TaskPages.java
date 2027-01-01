package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.color;
import static orgami.app.views.preferences.Declaring.free;
import static orgami.app.views.preferences.Declaring.joined;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;
import static orgami.app.views.preferences.Declaring.texts;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.command.CommandId;
import orgami.engine.preferences.ListPreferences;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.TodoPreferences;
import orgami.engine.preferences.TypedProperty;

/**
 * Tasks: the tables {@code [todo]} with its sequences and keywords, {@code [tags]}, {@code
 * [priorities]} and {@code [[property]]}, and the words of {@code [diagnostics]} that are no
 * keywords.
 */
final class TaskPages {
  private static final PreferencePath KEYWORDS = PreferencePath.of("todo", "keyword");
  private static final PreferencePath TAGS = PreferencePath.of("tags");
  private static final String[] TAG_LISTS = {"org-tag-alist", "org-tag-persistent-alist"};

  private TaskPages() {}

  static List<Page> pages() {
    return List.of(states(), tags(), priorities(), properties(), lists());
  }

  // --- States ----------------------------------------------------------------

  private static Page states() {
    return Page.of(
        Category.TASKS,
        "tasks/states",
        Block.of(
            "sequences",
            ItemList.Kind.of(
                    "sequence",
                    "todo.sequence",
                    (item, _) -> joined(item, "active") + " | " + joined(item, "done"),
                    context -> {
                      Set<String> taken = words(context.store());
                      return table(
                          "active",
                          List.of(free("NEW_STATE", taken)),
                          "done",
                          List.of(free("NEW_STATE_DONE", taken)));
                    },
                    Field.words("sequence.active", List.of()),
                    Field.words("sequence.done", List.of()).asRequired(),
                    Field.choice(
                        "sequence.type",
                        "sequence",
                        TodoPreferences.SequenceType.values(),
                        TodoPreferences.SequenceType.SEQUENCE))
                .withOrg("org-todo-keywords")),
        Block.of(
            "keywords",
            new NameList.Kind(
                "keyword",
                TaskPages::keywords,
                false,
                (field, word) -> KEYWORDS.key(word).key(field.key()),
                List.of(
                    Field.text("keyword.key", "").withOrg("org-todo-keywords"),
                    color("keyword.color").withOrg("org-todo-keyword-faces"),
                    Field.choice("keyword.log_enter", "log", LogMode.values(), LogMode.NONE)
                        .withOrg("org-todo-keywords"),
                    Field.choice("keyword.log_leave", "log", LogMode.values(), LogMode.NONE)
                        .withOrg("org-todo-keywords"),
                    Field.words("keyword.requires", List.of()))),
            Part.other(context -> CommandSection.of(context, List.of(CommandId.RENAME_KEYWORD)))),
        Block.of(
            "waiting",
            Field.flag("todo.enforce_dependencies", NONE.todo().enforceDependencies())
                .withOrg("org-enforce-todo-dependencies"),
            Field.flag(
                    "todo.enforce_checkbox_dependencies", NONE.todo().enforceCheckboxDependencies())
                .withOrg("org-enforce-todo-checkbox-dependencies")),
        Block.of(
            "repeating",
            Field.choice(
                    "todo.repeat_to_state",
                    "repeat-to-state",
                    List.of("", TodoPreferences.RepeatToState.Previous.WORD),
                    "")
                .orNamed(context -> keywords(context.store()))
                .orOther(Object::toString, text -> text)
                .withOrg("org-todo-repeat-to-state")),
        Block.of("words", Field.words("diagnostics.not_keywords", List.of())));
  }

  /** The words of the sequences. */
  static Set<String> words(PreferenceStore store) {
    Set<String> all = new LinkedHashSet<>();
    for (Map<?, ?> item : store.items(PreferencePath.of("todo", "sequence"))) {
      all.addAll(texts(item.get("active")));
      all.addAll(texts(item.get("done")));
    }
    return all;
  }

  /** The same, and those that have settings only. */
  private static List<String> keywords(PreferenceStore store) {
    Set<String> all = words(store);
    if (store.value(KEYWORDS).orElse(null) instanceof Map<?, ?> table) {
      table.keySet().forEach(word -> all.add(word.toString()));
    }
    return List.copyOf(all);
  }

  // --- Tags ------------------------------------------------------------------

  private static Page tags() {
    var defaults = NONE.tags();
    return Page.of(
        Category.TASKS,
        "tasks/tags",
        Block.of(
            "entries",
            Field.words("tags.persistent", defaults.persistent()).withOrg(TAG_LISTS),
            Field.flag("tags.inherit", defaults.inherit()).withOrg("org-use-tag-inheritance"),
            Field.words("tags.exclude_from_inheritance", defaults.excludeFromInheritance())
                .withOrg("org-tags-exclude-from-inheritance"),
            Field.whole("tags.column", defaults.column()).withOrg("org-tags-column"),
            Field.flag("tags.group_search", defaults.groupSearch()).withOrg("org-group-tags")),
        Block.of(
            "groups",
            ItemList.Kind.of(
                    "group",
                    "tags.group",
                    (item, _) -> joined(item, "tags"),
                    _ -> table("tags", List.of("new_tag")),
                    Field.words("group.tags", List.of()).asRequired(),
                    Field.text("group.parent", ""),
                    Field.flag("group.exclusive", true))
                .withOrg(TAG_LISTS)),
        Block.of(
            "each",
            new NameList.Kind(
                "tag",
                TaskPages::knownTags,
                true,
                (field, tag) -> TAGS.key(field.key()).key(tag),
                List.of(Field.text("tag.key", "").withOrg(TAG_LISTS), color("tag.color")))));
  }

  private static List<String> knownTags(PreferenceStore store) {
    Set<String> all = new LinkedHashSet<>();
    store.value(TAGS.key("persistent")).ifPresent(list -> all.addAll(texts(list)));
    for (Map<?, ?> item : store.items(TAGS.key("group"))) {
      if (item.get("parent") instanceof String parent) {
        all.add(parent);
      }
      all.addAll(texts(item.get("tags")));
    }
    for (String key : List.of("key", "color")) {
      if (store.value(TAGS.key(key)).orElse(null) instanceof Map<?, ?> table) {
        table.keySet().forEach(tag -> all.add(tag.toString()));
      }
    }
    return List.copyOf(all);
  }

  // --- Priorities, properties ------------------------------------------------

  private static Page priorities() {
    var defaults = NONE.priorities();
    return Page.of(
        Category.TASKS,
        "tasks/priorities",
        Block.of(
            "scale",
            Field.text("priorities.highest", defaults.highest().toString())
                .withOrg("org-priority-highest"),
            Field.text("priorities.lowest", defaults.lowest().toString())
                .withOrg("org-priority-lowest"),
            Field.text("priorities.default", defaults.standard().toString())
                .withOrg("org-priority-default")));
  }

  private static Page properties() {
    return Page.of(
        Category.TASKS,
        "tasks/properties",
        Block.of(
            "typed",
            ItemList.Kind.of(
                "property",
                "property",
                (item, _) ->
                    item.get("label") instanceof String label
                        ? label + " (" + text(item, "key") + ")"
                        : text(item, "key"),
                context ->
                    table(
                        "key",
                        free(
                            "NEW_PROPERTY",
                            context.store().items(PreferencePath.of("property")).stream()
                                .map(item -> text(item, "key").toUpperCase(Locale.ROOT))
                                .collect(Collectors.toSet()))),
                Field.text("property.key", "").asRequired().withOrg("org-global-properties"),
                Field.text("property.label", ""),
                Field.choice(
                        "property.type",
                        "type",
                        TypedProperty.Type.values(),
                        TypedProperty.Type.TEXT)
                    .allowing("values", TypedProperty.Type.ENUM.word()),
                Field.lines("property.values", List.of()).withOrg("org-global-properties"),
                Field.flag("property.inherit", false).withOrg("org-use-property-inheritance"),
                Field.flag("property.read_only", false))));
  }

  // --- Lists -----------------------------------------------------------------

  private static Page lists() {
    ListPreferences defaults = NONE.lists();
    List<String> dates = Field.words(ListPreferences.Date.values());
    return Page.of(
        Category.TASKS,
        "tasks/lists",
        Block.of(
            "rows",
            Field.choice("lists.tags", "row-tags", ListPreferences.Tags.values(), defaults.tags())
                .withOrg("org-agenda-show-inherited-tags"),
            Field.flag("lists.show_category", defaults.showCategory()),
            Field.flag("lists.show_priority", defaults.showPriority()),
            Field.of("lists.dates", new Field.Checks("row-dates", dates), dates),
            Field.flag("lists.habit_graph", defaults.habitGraph())),
        Block.of(
            "look",
            Field.choice(
                "lists.done_style",
                "done-style",
                ListPreferences.DoneStyle.values(),
                defaults.doneStyle()),
            Field.of("lists.soon_days", new Field.Whole(), ABSENT)),
        Block.of(
            "clicks",
            Field.choice(
                "lists.open_with",
                "open-with",
                ListPreferences.OpenWith.values(),
                defaults.openWith()),
            Field.choice(
                "lists.open_in", "open-in", ListPreferences.OpenIn.values(), defaults.openIn()),
            Field.choice(
                "lists.keyword_click",
                "keyword-click",
                ListPreferences.KeywordClick.values(),
                defaults.keywordClick())),
        Block.of(
            "order",
            Field.words("lists.default_sort", defaults.defaultSort())
                .withOrg("org-agenda-sorting-strategy"),
            Field.flag("lists.sticky_titles", defaults.stickyTitles())));
  }
}
