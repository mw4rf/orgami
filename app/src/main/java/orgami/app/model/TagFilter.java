package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.query.Query;

/**
 * The tags that the user has chosen in the sidebar, and those that are left out. Immutable.
 *
 * @param any whether one of the chosen tags is enough; else an entry has them all
 * @param tags the chosen ones, sorted
 * @param without those that no entry may have, sorted; none of them is chosen
 */
public record TagFilter(boolean any, List<String> tags, List<String> without) {
  public static final TagFilter NONE = new TagFilter(false, List.of(), List.of());

  /** What the user asks for with one tag. */
  public enum Step {
    /** The tag alone; if it is alone already, no tag. */
    ALONE,
    /** The tag beside the others, or no longer. */
    ADD,
    /** No entry with the tag, or no longer. */
    LEAVE_OUT
  }

  public TagFilter {
    tags = tags.stream().distinct().sorted().toList();
    Set<String> chosen = Set.copyOf(tags);
    without = without.stream().filter(tag -> !chosen.contains(tag)).distinct().sorted().toList();
  }

  public boolean isEmpty() {
    return tags.isEmpty() && without.isEmpty();
  }

  /** Whether a tag is all that there is. */
  public boolean isAlone(String tag) {
    return tags.equals(List.of(tag)) && without.isEmpty();
  }

  public TagFilter after(Step step, String tag) {
    return switch (step) {
      case ALONE -> isAlone(tag) ? cleared() : new TagFilter(any, List.of(tag), List.of());
      case ADD ->
          tags.contains(tag)
              ? new TagFilter(any, less(tags, tag), without)
              : new TagFilter(any, more(tags, tag), without);
      case LEAVE_OUT ->
          without.contains(tag)
              ? new TagFilter(any, tags, less(without, tag))
              : new TagFilter(any, less(tags, tag), more(without, tag));
    };
  }

  /** Returns no tag, with the same choice between all and any. */
  public TagFilter cleared() {
    return new TagFilter(any, List.of(), List.of());
  }

  public TagFilter matching(boolean anyOfThem) {
    return new TagFilter(anyOfThem, tags, without);
  }

  /** Returns this filter with other names for some tags; a tag without a name leaves it. */
  public TagFilter with(Function<String, Optional<String>> name) {
    UnaryOperator<List<String>> renamed =
        some -> some.stream().flatMap(tag -> name.apply(tag).stream()).toList();
    return new TagFilter(any, renamed.apply(tags), renamed.apply(without));
  }

  private static List<String> less(List<String> tags, String tag) {
    return tags.stream().filter(one -> !one.equals(tag)).toList();
  }

  private static List<String> more(List<String> tags, String tag) {
    return Stream.concat(tags.stream(), Stream.of(tag)).toList();
  }

  /** Returns what an entry must be, each part of it. */
  List<Query> parts() {
    List<Query> parts = new ArrayList<>();
    List<Query> chosen = tags.stream().<Query>map(Query.Tag::new).toList();
    if (any && chosen.size() > 1) {
      parts.add(new Query.Or(chosen));
    } else {
      parts.addAll(chosen);
    }
    without.forEach(tag -> parts.add(new Query.Not(new Query.Tag(tag))));
    return parts;
  }

  /** Returns the filter in words, such as "a or b, without c"; empty if there is none. */
  public String words(Messages messages) {
    String left =
        without.isEmpty()
            ? ""
            : messages.text("filter.without", joined(without, "filter.without.last", messages));
    if (tags.isEmpty()) {
      return left;
    }
    String chosen = joined(tags, any ? "filter.any.last" : "filter.all.last", messages);
    return left.isEmpty() ? chosen : messages.text("filter.next", chosen, left);
  }

  /**
   * @param last the key of the text that joins the last tag to the others
   */
  private static String joined(List<String> tags, String last, Messages messages) {
    String text = tags.getFirst();
    for (int i = 1; i < tags.size(); i++) {
      text = messages.text(i == tags.size() - 1 ? last : "filter.next", text, tags.get(i));
    }
    return text;
  }

  /** Describes the size only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TagFilter[any=" + any + ", tags=" + tags.size() + ", without=" + without.size() + "]";
  }
}
