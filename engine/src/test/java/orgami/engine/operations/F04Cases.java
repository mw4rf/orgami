package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.TagSettings;

/** F04: {@link SetTags}, {@link RenameTag} and {@link RemoveTag}. */
final class F04Cases implements FeatureCases {
  private static final String RENAME = "orgami-oracle-rename-tag-everywhere";
  private static final String REMOVE = "orgami-oracle-remove-tag-everywhere";
  private static final String CLEAR = "C-a C-k ";
  private static final String ENTER = "RET";

  /** {@code org-tag--invalid-char-re}. */
  private static final Pattern NOT_IN_A_TAG = Pattern.compile("[^\\p{L}\\p{M}\\p{Nl}\\p{Nd}_@#%]");

  private static final String[] TAGS = {"a", "b", "x", "\u00E9t\u00E9", "\u6F22", "@home", "a_1%"};
  private static final String[] WRONG = {"", "a-b", "a:b", " a", "a\n* b", "\uD83D", "\u20AC"};

  @Override
  public String feature() {
    return "F04";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-set-tags-command",
        (step, file, entry) -> new SetTags(typed(step, file, entry)),
        RENAME,
        (step, _, _) -> new RenameTag(step.text(0), step.text(1)),
        REMOVE,
        (step, _, _) -> new RemoveTag(step.text(0)));
  }

  /**
   * Tags given to a headline without any would go before a carriage return that is the end of the
   * title: orgami refuses ({@link PriorityAndTagsTest}). The variant is for texts without tags, so
   * those of the result are new.
   */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return variant != Variant.MIXED_CARRIAGE_RETURNS
        || one.expected(one.profiles().getFirst())
            .lines()
            .noneMatch(line -> line.matches("\\*+ (.*[ \t])?:[^ \t]+:"));
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new SetTags(anyTags(random)),
        (random, file, _) ->
            new RenameTag(
                written(random, file),
                random.nextInt(12) == 0
                    ? WRONG[random.nextInt(WRONG.length)]
                    : random.nextBoolean()
                        ? written(random, file)
                        : TAGS[random.nextInt(TAGS.length)]),
        (random, file, _) -> new RemoveTag(written(random, file)));
  }

  /**
   * The tags that the prompt of Emacs returns. It proposes the present ones, and any character that
   * a tag cannot have separates two (oracle {@code tags-invalid-characters}); the operation itself
   * refuses such a tag.
   */
  private static List<String> typed(Step step, OrgFile file, int entry) {
    String keys = step.input().orElseThrow();
    if (!keys.endsWith(ENTER)) {
      throw new IllegalArgumentException("keys: " + keys);
    }
    String text = keys.substring(0, keys.length() - ENTER.length()).stripTrailing();
    TagSettings offered = file.settings().tags();
    if (offered.offered().stream().anyMatch(tag -> tag.key().isPresent())) {
      return chosen(
          offered,
          file.document().allEntries().get(entry).headline().tagNames(file.document().source()),
          text);
    }
    List<String> tags = new ArrayList<>();
    if ((text + " ").startsWith(CLEAR)) {
      text = text.substring(Math.min(text.length(), CLEAR.length()));
    } else {
      tags.addAll(
          file.document().allEntries().get(entry).headline().tagNames(file.document().source()));
    }
    NOT_IN_A_TAG.splitAsStream(text).filter(Predicate.not(String::isEmpty)).forEach(tags::add);
    return tags;
  }

  /**
   * The tags after a key of the fast selection, which opens where the file gives keys to its tags.
   * Emacs then writes all of them in the order of the {@code #+TAGS:} line; orgami adds the new one
   * at the end, as for a tag that is typed.
   */
  private static List<String> chosen(TagSettings settings, List<String> own, String key) {
    List<String> order = settings.offered().stream().map(TagSettings.Offered::tag).toList();
    String added =
        settings.offered().stream()
            .filter(tag -> tag.key().filter(key::equals).isPresent())
            .map(TagSettings.Offered::tag)
            .findFirst()
            .orElseThrow();
    return settings.added(own, List.of(added)).stream()
        .sorted(Comparator.comparingInt(order::indexOf))
        .toList();
  }

  /** A tag of the file, if it has one. */
  private static String written(Random random, OrgFile file) {
    List<String> tags =
        Stream.of(
                file.document().allEntries().stream()
                    .flatMap(entry -> entry.headline().tagNames(file.document().source()).stream()),
                file.settings().tags().fileTags().stream(),
                file.settings().tags().offered().stream().map(TagSettings.Offered::tag))
            .flatMap(Function.identity())
            .distinct()
            .toList();
    return tags.isEmpty()
        ? TAGS[random.nextInt(TAGS.length)]
        : tags.get(random.nextInt(tags.size()));
  }

  private static List<String> anyTags(Random random) {
    List<String> tags = new ArrayList<>();
    for (int i = random.nextInt(4); i > 0; i--) {
      tags.add(TAGS[random.nextInt(TAGS.length)]);
    }
    if (random.nextInt(12) == 0) {
      tags.add(WRONG[random.nextInt(WRONG.length)]);
    }
    return tags;
  }
}
