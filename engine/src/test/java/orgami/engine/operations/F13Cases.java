package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** F13: {@link Promote} and {@link Demote}. */
final class F13Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F13";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-promote-subtree", (_, _, _) -> new Promote(true),
        "org-demote-subtree", (_, _, _) -> new Demote(true),
        "org-do-promote", (_, _, _) -> new Promote(false),
        "org-do-demote", (_, _, _) -> new Demote(false));
  }

  /** Refused: with adapt_indentation, where a carriage return is a character of its line. */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return variant != Variant.MIXED_CARRIAGE_RETURNS
        || !one.settings().contains("adapt_indentation");
  }

  /**
   * Text in the entry is indented with the rest. Where the next headline gets a star, the harness
   * would put it after that star.
   */
  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return neighbours != HostileNeighbours.INSIDE
        || !one.settings().contains("adapt_indentation")
            && !one.steps().getFirst().command().equals("org-demote-subtree");
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new Promote(random.nextBoolean()),
        (random, _, _) -> new Demote(random.nextBoolean()));
  }

  /** Emacs changes the text, then reports an error; orgami writes the same text without one. */
  @Override
  public Map<String, Deviation> deviations() {
    return Map.of(
        "demote-subtree-empty-headline",
        new Deviation(
            Map.of(
                "org-defaults", Map.of(OperationCase.INPUT, StructureTest.EMPTY_HEADLINES),
                "sample-preferences", Map.of(OperationCase.INPUT, StructureTest.EMPTY_HEADLINES)),
            Optional.empty(),
            true));
  }

  /** The replay wants a refusal wherever Emacs fails: see {@link StructureTest}. */
  @Override
  public Map<String, String> notReplayed() {
    return Map.of(
        "demote-subtree-empty-headline",
        "Emacs fails and orgami does not: StructureTest.demotesEmptyHeadlines");
  }
}
