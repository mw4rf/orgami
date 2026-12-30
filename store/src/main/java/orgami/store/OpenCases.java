package orgami.store;

import java.util.List;

/**
 * What waits for the word of the user, given by {@link WriteCoordinator#settle}: it would be in the
 * {@link StartUp} of the next start too.
 *
 * @param interrupted writes and moves that orgami cannot conclude on: {@link
 *     StartUp.Conclusion#CHANGED_ELSEWHERE} and {@link StartUp.Conclusion#IN_BOTH_PLACES}
 * @param halfPairs the pairs of changes of which only the first was made
 */
public record OpenCases(List<StartUp.Interrupted> interrupted, List<StartUp.HalfPair> halfPairs) {
  static final OpenCases NONE = new OpenCases(List.of(), List.of());

  public OpenCases {
    interrupted = List.copyOf(interrupted);
    halfPairs = List.copyOf(halfPairs);
  }
}
