package orgami.cli.apply;

import orgami.engine.operations.Operation;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.WriteRequest;

/**
 * An operation and what it is for.
 *
 * @param byContent whether the entry must not be designated by its identifier, because the change
 *     gives it, takes it away or can move it (plan/SAFETY.md §5)
 */
record Change(Place place, Operation operation, boolean byContent) {
  static Change of(Place place, Operation operation) {
    return new Change(place, operation, false);
  }

  /** The same change with another object to plan it. */
  Change with(Operation other) {
    return new Change(place, other, byContent);
  }

  WriteRequest request(OperationRequests requests) {
    if (place.isNew()) {
      return requests.creating(operation, place.path());
    }
    if (!place.isEntry()) {
      return requests.onFile(operation, place.path());
    }
    var document = place.existing().document();
    return requests.onEntry(
        operation,
        place.path(),
        byContent
            ? EntryRef.captureByContent(document, place.entry())
            : EntryRef.capture(document, place.entry()));
  }
}
