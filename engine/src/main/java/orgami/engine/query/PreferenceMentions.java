package orgami.engine.query;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

/**
 * Where a preferences file names a tag or a task keyword, for whoever changes it in the files of
 * notes. A query names it if a part of it asks for it. What only the defaults say is not there.
 */
public final class PreferenceMentions {
  private final PreferencesDocument document;
  private final List<String> found = new ArrayList<>();

  private PreferenceMentions(PreferencesDocument document) {
    this.document = document;
  }

  /** Returns the paths of the values, as {@link PreferencePath} writes them. */
  public static List<String> ofTag(PreferencesDocument document, String tag) {
    PreferenceMentions mentions = new PreferenceMentions(document);
    PreferencePath tags = PreferencePath.of("tags");
    mentions.look(tags.key("persistent"), holds(tag));
    mentions.look(tags.key("exclude_from_inheritance"), holds(tag));
    mentions.each(
        tags.key("group"),
        group -> {
          mentions.look(group.key("parent"), tag::equals);
          mentions.look(group.key("tags"), holds(tag));
        });
    mentions.look(tags.key("key").key(tag), _ -> true);
    mentions.look(tags.key("color").key(tag), _ -> true);
    mentions.each(
        PreferencePath.of("capture", "template"),
        template -> mentions.look(template.key("tags"), holds(tag)));
    mentions.queries(part -> part instanceof Query.Tag(String name) && name.equals(tag));
    return List.copyOf(mentions.found);
  }

  /** Does the same for a task keyword, but for the sections that declare it. */
  public static List<String> ofKeyword(PreferencesDocument document, String word) {
    PreferenceMentions mentions = new PreferenceMentions(document);
    mentions.each(
        PreferencePath.of("capture", "template"),
        template -> mentions.look(template.key("keyword"), word::equals));
    mentions.queries(part -> part instanceof Query.Keyword(String name) && name.equals(word));
    return List.copyOf(mentions.found);
  }

  private void each(PreferencePath array, Consumer<PreferencePath> action) {
    if (document.value(array).orElse(null) instanceof List<?> items) {
      for (int i = 0; i < items.size(); i++) {
        action.accept(array.item(i));
      }
    }
  }

  private void look(PreferencePath path, Predicate<Object> names) {
    if (document.value(path).filter(names).isPresent()) {
      found.add(path.toString());
    }
  }

  private static Predicate<Object> holds(String word) {
    return value -> value instanceof List<?> items && items.contains(word);
  }

  private void queries(Predicate<Query> names) {
    Predicate<Object> asks =
        value ->
            value instanceof String text
                && QueryParser.parse(text, document.result().preferences().properties())
                    instanceof ParsedQuery.Valid(Query query)
                && anyPart(query, names);
    each(
        PreferencePath.of("view"),
        view -> each(view.key("block"), block -> look(block.key("query"), asks)));
    each(PreferencePath.of("reminder"), reminder -> look(reminder.key("query"), asks));
    look(PreferencePath.of("ical", "include"), asks);
    PreferencePath journal = PreferencePath.of("ui", "journal");
    look(journal.key("under_way"), asks);
    each(journal.key("section"), section -> look(section.key("query"), asks));
  }

  private static boolean anyPart(Query query, Predicate<Query> names) {
    return switch (query) {
      case Query.And(List<Query> parts) -> parts.stream().anyMatch(part -> anyPart(part, names));
      case Query.Or(List<Query> parts) -> parts.stream().anyMatch(part -> anyPart(part, names));
      case Query.Not(Query part) -> anyPart(part, names);
      default -> names.test(query);
    };
  }
}
