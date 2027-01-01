package orgami.app.platform;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks the system for objects that it gives later, on a thread of its own, and keeps an answer that
 * comes after its time from being that of another request.
 *
 * <p>Nothing in an answer says which request it is for. So a slot is given to one request, and to
 * no other before the answer of that one has come: what comes late lands where nobody reads, and is
 * released at the next request or at {@link #releaseLate}. A request that is never answered costs
 * its slot, and no more.
 *
 * <p>For one thread.
 *
 * @param <O> an object of the system, which whoever takes it out of a slot has to release
 * @param <S> where the answer of one request comes
 */
final class LateAnswers<O, S extends LateAnswers.Slot<O>> {
  /** Where the system puts an answer, once for each request. */
  interface Slot<O> {
    /** Waits for the answer and takes it out; empty if none came in time. */
    Optional<O> await(Duration limit);

    void release(O answer);
  }

  private final Supplier<S> maker;

  /** Those whose last request was answered. */
  private final Deque<S> free = new ArrayDeque<>();

  /** Those whose answer has still to come. */
  private final List<S> waiting = new ArrayList<>();

  LateAnswers(Supplier<S> maker) {
    this.maker = maker;
  }

  /**
   * Makes a request and waits for its answer.
   *
   * @param request has the system put the answer in the slot, once
   * @return the answer, which is the caller's to release; empty if it did not come in time
   */
  Optional<O> ask(Duration limit, Consumer<S> request) {
    releaseLate();
    S slot = free.isEmpty() ? maker.get() : free.pop();
    // Before the request: if it fails halfway, nobody knows whether an answer comes.
    waiting.add(slot);
    request.accept(slot);
    Optional<O> answer = slot.await(limit);
    if (answer.isPresent()) {
      waiting.remove(slot);
      free.push(slot);
    }
    return answer;
  }

  /** Releases the answers that came after their time. It does not wait for the others. */
  void releaseLate() {
    for (Iterator<S> all = waiting.iterator(); all.hasNext(); ) {
      S slot = all.next();
      Optional<O> late = slot.await(Duration.ZERO);
      if (late.isPresent()) {
        all.remove();
        free.push(slot);
        slot.release(late.get());
      }
    }
  }
}
