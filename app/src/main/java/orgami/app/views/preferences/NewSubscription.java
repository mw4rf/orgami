package orgami.app.views.preferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.app.session.EditOutcome;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;

/**
 * A calendar by address that the user adds. It is not in the file before it has an address that the
 * reader of the file takes, as it would be fetched; then it is added with all that is written of
 * it, and is an item of the file like the others.
 */
final class NewSubscription implements Form.Values {
  /** In the order in which the file has them. */
  private static final List<String> KEYS =
      List.of("url", "name", "color", "refresh_minutes", "allow_http");

  private final PreferenceStore store;
  private final PreferencePath array;
  private boolean saved;

  NewSubscription(PreferenceStore store, PreferencePath array) {
    this.store = store;
    this.array = array;
  }

  /** Whether the file has it. */
  boolean isSaved() {
    return saved;
  }

  @Override
  public PreferencesDocument document() {
    return store.document();
  }

  @Override
  public boolean isSet(PreferencePath path) {
    return saved && store.isSet(path);
  }

  @Override
  public Optional<Object> value(PreferencePath path) {
    return saved ? store.value(path) : Optional.empty();
  }

  @Override
  public boolean isEnough(List<PreferencesChange> changes) {
    return saved || table(changes).containsKey("url");
  }

  @Override
  public void submit(List<PreferencesChange> changes, Consumer<EditOutcome> done) {
    if (saved) {
      store.submit(changes, done);
      return;
    }
    // What is on its way may change how many there are.
    store.whenIdle(() -> {
      if (saved) {
        store.submit(changes, done);
        return;
      }
      store.submit(
          List.of(new PreferencesChange.Insert(array, store.items(array).size(), table(changes))),
          outcome -> {
            saved |= outcome instanceof EditOutcome.Written;
            done.accept(outcome);
          });
    });
  }

  private static Map<String, Object> table(List<PreferencesChange> changes) {
    Map<String, Object> table = new LinkedHashMap<>();
    for (String key : KEYS) {
      for (PreferencesChange change : changes) {
        if (change instanceof PreferencesChange.Set(PreferencePath path, Object value)
            && path.steps().getLast().equals(key)) {
          table.put(key, value);
        }
      }
    }
    return table;
  }
}
