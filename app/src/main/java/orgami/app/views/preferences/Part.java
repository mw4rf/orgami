package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.engine.preferences.PreferencePath;

/**
 * What a block holds, as it is declared: it can tell its keys without a control, a file or an item
 * of a list, and makes the {@link Section} that is shown.
 */
interface Part {
  /** The table of the keys of a page: the whole file. */
  PreferencePath TOP = new PreferencePath(List.of());

  /**
   * A key of the file that is edited in a part.
   *
   * @param key as the file writes it, with {@code []} for an item of a list and {@code <name>} for
   *     a name that the user chooses, such as {@code view[].block[].query}
   * @param field how it is edited; empty for the shortcut of a command
   * @param titleKey the key of its title
   * @param hintKey the key of its explanation, which the bundles may not have
   * @param org the Org variables that it stands for
   * @param nextStart whether a change applies at the next start only
   */
  record Entry(
      String key,
      Optional<Field> field,
      String titleKey,
      String hintKey,
      List<String> org,
      boolean nextStart) {
    static Entry of(String key, Field field) {
      return new Entry(
          key,
          Optional.of(field),
          field.nameKey(),
          field.hintKey(),
          field.org(),
          field.nextStart());
    }
  }

  /**
   * Makes what is shown.
   *
   * @param table the item of a list that the part belongs to; {@link #TOP} on a page
   * @param titled whether the part shows its own title, if it has one: the first part of a block
   *     leaves it to the block
   */
  Section section(Context context, PreferencePath table, boolean titled);

  /**
   * Returns the keys that are edited here, in order.
   *
   * @param table what stands before them, with the dot at its end; empty on a page
   */
  Stream<Entry> entries(Host host, String table);

  /**
   * Returns what the search finds of a part that a whole page is about and that shows no key: an
   * entry with an empty key. Nothing for any other part.
   */
  default Optional<Entry> offer(Page page, Block block) {
    return Optional.empty();
  }

  /** Returns the key of its title, for a part that has one; that of a sentence has more: .hint. */
  default Optional<String> titleKey() {
    return Optional.empty();
  }

  /** Some fields: on a page those of the keys that their ids say, in a list those of its item. */
  static Part fields(Field... fields) {
    return new Fields(List.of(fields), Form.Manner::usual);
  }

  /** The same, where some fields are folded as long as they have no use. */
  static Part folding(BiPredicate<PreferenceStore, Field> isFolded, Field... fields) {
    return new Fields(
        List.of(fields),
        context ->
            Form.Manner.usual(context).folding(field -> isFolded.test(context.store(), field)));
  }

  /** Something that shows no key of the file. */
  static Part other(Function<Context, Section> section) {
    return new Other(section);
  }

  /** Returns the path of keys with dots between them, in a table. */
  static PreferencePath below(PreferencePath table, String keys) {
    PreferencePath path = table;
    for (String key : keys.split("\\.")) {
      path = path.key(key);
    }
    return path;
  }

  record Fields(List<Field> fields, Function<Context, Form.Manner> manner) implements Part {
    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      boolean top = table.equals(TOP);
      return new Form(
          context,
          fields.stream()
              .map(field ->
                  new Form.Place(
                      field.on(context.host()), below(table, top ? field.id() : field.key())))
              .toList(),
          manner.apply(context));
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return fields.stream()
          .map(field ->
              Entry.of(table.isEmpty() ? field.id() : table + field.key(), field.on(host)));
    }
  }

  record Other(Function<Context, Section> make) implements Part {
    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return make.apply(context);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return Stream.empty();
    }
  }
}
