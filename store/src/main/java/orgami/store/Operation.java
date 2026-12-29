package orgami.store;

import java.nio.file.Path;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import orgami.orgcore.edit.EditPlan;

/**
 * A change of one file as the {@link WriteCoordinator} sees it: a function from what the file holds
 * to a plan. The store knows no operation (plan/ARCHITECTURE.md §1).
 *
 * <p>It is called on the thread of the coordinator, once per write, with the file as just read. It
 * does no I/O and keeps nothing: what it returns is applied to this text and no other. An exception
 * is a defect and refuses the write.
 */
@FunctionalInterface
public interface Operation {
  Outcome plan(Base base);

  /**
   * What the plan is made on.
   *
   * @param file the file, as the request names it
   * @param text its text, its document and the settings it was parsed with; empty for a new file
   * @param entry the entry that the reference of the request designates, by its place in {@code
   *     Document.allEntries}; empty if the request is for the whole file
   */
  record Base(Path file, OrgText text, OptionalInt entry) {
    public Base {
      Objects.requireNonNull(file);
      Objects.requireNonNull(text);
      Objects.requireNonNull(entry);
    }
  }

  /** What an operation wants. */
  sealed interface Outcome {
    /** This change. A plan without any edit is the same as {@link NoChange}. */
    record Change(EditPlan plan) implements Outcome {
      public Change {
        Objects.requireNonNull(plan);
      }
    }

    /** The file is already as it should be: nothing is written. */
    record NoChange() implements Outcome {}

    /**
     * The operation cannot be done here.
     *
     * @param key why, for the interface to translate: letters, digits, dots and hyphens, so that it
     *     cannot hold text of the file
     */
    record Refused(String key) implements Outcome {
      private static final Pattern KEY = Pattern.compile("[A-Za-z0-9.-]{1,80}");

      /**
       * @throws IllegalArgumentException if this is not a key
       */
      public Refused {
        if (!KEY.matcher(key).matches()) {
          throw new IllegalArgumentException("not a key");
        }
      }
    }
  }
}
