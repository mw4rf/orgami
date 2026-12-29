package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** F08: {@link SetTitle}. */
final class F08Cases implements FeatureCases {
  private static final String[] TITLES = {
    "a",
    "Run  far",
    "",
    " b\t",
    "TODO",
    "TODO x",
    "[#A] x",
    "x [#C] y",
    "x :a:",
    "COMMENT x",
    ":a:",
    "two\nlines",
    "漢字 \uD83D\uDE00",
    "[1/2] [[id:x][y]]",
    "* x",
    ":END:",
    "#+begin_src"
  };

  @Override
  public String feature() {
    return "F08";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of("org-edit-headline", (step, _, _) -> new SetTitle(step.text(0)));
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, _, _) -> new SetTitle(any(random, TITLES)));
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry("title-cookie-like", Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY)),
        entry("title-keyword-like", Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY)),
        entry("title-lower-case-cookie", Deviation.refuses(Refusal.PRIORITY_IN_TITLE)),
        entry("title-tags-like", Deviation.refuses(Refusal.HEADLINE_READ_DIFFERENTLY)));
  }

  static String any(Random random, String[] texts) {
    return texts[random.nextInt(texts.length)];
  }
}
