package orgami.app.views.preferences;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import orgami.app.session.EditOutcome;
import orgami.app.session.Session;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.TodoPreferences;

/**
 * What the window reads and changes: the file as the session knows it. The changes are made one
 * after the other, each on the document that the one before has left. Used on the JavaFX
 * Application Thread.
 */
final class PreferenceStore implements Form.Values {
  private record Request(List<PreferencesChange> changes, Consumer<EditOutcome> done) {}

  /**
   * The lists that are not empty without the file. When one of their items changes, they are
   * written first: a list of the file replaces them.
   */
  private static final Map<PreferencePath, List<Map<String, Object>>> BUILT_IN =
      Map.of(
          PreferencePath.of("todo", "sequence"),
          TodoPreferences.DEFAULTS.sequences().stream()
              .map(sequence ->
                  Map.<String, Object>of("active", sequence.active(), "done", sequence.done()))
              .toList());

  /**
   * A list of the file that names items of an array of tables.
   *
   * @param items the array
   * @param key the name of an item in its table
   * @param list the list
   * @param ignoresCase whether two names are the same whatever their letter case
   */
  private record Naming(
      PreferencePath items, String key, PreferencePath list, boolean ignoresCase) {
    boolean isSame(String name, Object other) {
      return other instanceof String text
          && (ignoresCase ? name.equalsIgnoreCase(text) : name.equals(text));
    }
  }

  /**
   * The lists that may name nothing else than an item that is there. When the window gives an item
   * another name or takes it out, they change too: the file would be refused otherwise.
   */
  private static final List<Naming> NAMINGS =
      List.of(
          new Naming(
              PreferencePath.of("ui", "journal", "section"),
              "name",
              PreferencePath.of("ui", "journal", "parts"),
              false),
          new Naming(
              PreferencePath.of("property"),
              "key",
              PreferencePath.of("notes", "daily", "properties"),
              true));

  private final Session session;
  private final Runnable written;
  private final Deque<Request> requests = new ArrayDeque<>();
  private final List<Runnable> waiting = new ArrayList<>();
  private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
  private PreferencesDocument document;

  /**
   * @param written runs after each change that was made, when the one who asked for it has been
   *     told
   */
  PreferenceStore(Session session, Runnable written) {
    this.session = session;
    this.written = written;
    this.document = session.documentProperty().get().orElse(PreferencesDocument.EMPTY);
  }

  @Override
  public PreferencesDocument document() {
    return document;
  }

  /** Takes the document of the session, whatever it is based on. */
  void follow(PreferencesDocument current) {
    document = current;
  }

  /** Whether a change is on its way to the file. */
  ReadOnlyBooleanProperty busyProperty() {
    return busy.getReadOnlyProperty();
  }

  /** Runs something once no change is on its way any more, which may be at once. */
  void whenIdle(Runnable action) {
    if (busy.get()) {
      waiting.add(action);
    } else {
      action.run();
    }
  }

  @Override
  public boolean isSet(PreferencePath path) {
    return document.value(path).isPresent();
  }

  /** Returns the items of an array of tables. */
  List<Map<?, ?>> items(PreferencePath path) {
    List<Map<?, ?>> items = new ArrayList<>();
    if (document.value(path).orElseGet(() -> BUILT_IN.getOrDefault(path, List.of()))
        instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> table) {
          items.add(table);
        }
      }
    }
    return items;
  }

  /** Returns what applies at a path: the value of the file or of a built-in list. */
  @Override
  public Optional<Object> value(PreferencePath path) {
    Optional<Object> written = document.value(path);
    if (written.isPresent()) {
      return written;
    }
    return missing(path)
        .map(list -> {
          Object at = BUILT_IN.get(list);
          for (Object step : path.steps().subList(list.steps().size(), path.steps().size())) {
            at =
                switch (at) {
                  case List<?> items when step instanceof Integer index && index < items.size() ->
                      items.get(index);
                  case Map<?, ?> table -> table.get(step);
                  case null, default -> null;
                };
          }
          return at;
        });
  }

  /** Returns the built-in list that a path is in, if the file has none of its own. */
  private Optional<PreferencePath> missing(PreferencePath path) {
    return BUILT_IN.keySet().stream()
        .filter(list ->
            path.steps().size() >= list.steps().size()
                && path.steps().subList(0, list.steps().size()).equals(list.steps())
                && document.value(list).isEmpty())
        .findFirst();
  }

  /** Asks for changes, which are made together or not at all. */
  @Override
  public void submit(List<PreferencesChange> changes, Consumer<EditOutcome> done) {
    requests.add(new Request(changes, done));
    if (!busy.get()) {
      busy.set(true);
      next();
    }
  }

  /** Returns the changes of the lists that name what other changes rename or take out. */
  private List<PreferencesChange> following(List<PreferencesChange> changes) {
    List<PreferencesChange> following = new ArrayList<>();
    for (Naming naming : NAMINGS) {
      if (!(document.value(naming.list()).orElse(null) instanceof List<?> before)) {
        continue;
      }
      List<Object> names = new ArrayList<>(before);
      for (PreferencesChange change : changes) {
        List<Map<?, ?>> items = items(naming.items());
        for (int i = 0; i < items.size(); i++) {
          PreferencePath item = naming.items().item(i);
          if (!(items.get(i).get(naming.key()) instanceof String name)) {
            continue;
          }
          if (change.equals(new PreferencesChange.Remove(item))) {
            names.removeIf(other -> naming.isSame(name, other));
          } else if (change instanceof PreferencesChange.Set(PreferencePath path, Object value)
              && path.equals(item.key(naming.key()))) {
            names.replaceAll(other -> naming.isSame(name, other) ? value : other);
          }
        }
      }
      if (!names.equals(before)) {
        following.add(
            names.isEmpty()
                ? new PreferencesChange.Remove(naming.list())
                : new PreferencesChange.Set(naming.list(), List.copyOf(names)));
      }
    }
    return following;
  }

  private void next() {
    Request request = requests.poll();
    if (request == null) {
      busy.set(false);
      List<Runnable> now = List.copyOf(waiting);
      waiting.clear();
      // One may ask for a change, for which those after it wait again.
      now.forEach(this::whenIdle);
      return;
    }
    List<PreferencesChange> changes = new ArrayList<>();
    request.changes().stream()
        .flatMap(change -> missing(change.path()).stream())
        .distinct()
        .forEach(list -> {
          for (Map<String, Object> item : BUILT_IN.get(list)) {
            changes.add(new PreferencesChange.Insert(list, changes.size(), item));
          }
        });
    changes.addAll(request.changes());
    changes.addAll(following(request.changes()));
    session.edit(
        document,
        changes,
        outcome -> {
          List<Request> told = new ArrayList<>(List.of(request));
          switch (outcome) {
            case EditOutcome.Written(PreferencesDocument written) -> document = written;
            case EditOutcome.Outdated(PreferencesDocument current) -> {
              document = current;
              // They were made for what the window showed, too.
              told.addAll(requests);
              requests.clear();
            }
            case EditOutcome.Refused _, EditOutcome.Failed _ -> {}
          }
          told.forEach(asked -> asked.done().accept(outcome));
          if (outcome instanceof EditOutcome.Written) {
            written.run();
          }
          next();
        });
  }
}
