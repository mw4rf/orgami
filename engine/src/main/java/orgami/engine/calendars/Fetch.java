package orgami.engine.calendars;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Asks an address once for its calendar.
 *
 * <p>No exception crosses this interface: whatever goes wrong is a {@link Answer.Failed}. Nothing
 * that an answer or a request says of itself by {@code toString} is a text of the calendar, of its
 * server or of its address.
 */
@FunctionalInterface
public interface Fetch {
  /**
   * What is asked for.
   *
   * @param entityTag what the last {@link Answer.Fresh} of this address said of itself, if anything
   * @param lastModified the same
   */
  record Request(Address address, Optional<String> entityTag, Optional<String> lastModified) {
    public Request {
      Objects.requireNonNull(address);
      Objects.requireNonNull(entityTag);
      Objects.requireNonNull(lastModified);
    }

    /** Asks for the calendar whatever was read before. */
    public static Request first(Address address) {
      return new Request(address, Optional.empty(), Optional.empty());
    }

    /** Whether there is something to compare with, without which no answer is "not changed". */
    public boolean isConditional() {
      return entityTag.isPresent() || lastModified.isPresent();
    }

    @Override
    public String toString() {
      return "Request[address=" + address + ", conditional=" + isConditional() + "]";
    }
  }

  /** What came of it. */
  sealed interface Answer {
    /**
     * A file that begins as a calendar does; whether it is one is for {@link
     * orgami.engine.ical.ReadCalendar} to say.
     *
     * @param bytes the file, decompressed; not copied, the caller's own
     * @param entityTag for the next {@link Request}, as the server wrote it
     * @param lastModified the same
     */
    record Fresh(byte[] bytes, Optional<String> entityTag, Optional<String> lastModified)
        implements Answer {
      public Fresh {
        Objects.requireNonNull(bytes);
        Objects.requireNonNull(entityTag);
        Objects.requireNonNull(lastModified);
      }

      @Override
      public String toString() {
        return "Fresh[bytes=" + bytes.length + "]";
      }
    }

    /** What was read before still holds. Only ever the answer to a conditional request. */
    record NotChanged() implements Answer {}

    /**
     * There is no calendar this time.
     *
     * @param status the status of the server, if and only if the kind is {@link Kind#REFUSED}; a
     *     number that a log may hold
     */
    record Failed(Kind kind, OptionalInt status) implements Answer {
      public Failed {
        if (status.isPresent() != (kind == Kind.REFUSED)) {
          throw new IllegalArgumentException("a status goes with REFUSED, and with it only");
        }
      }

      /** A failure of any kind but {@link Kind#REFUSED}. */
      public static Failed of(Kind kind) {
        return new Failed(kind, OptionalInt.empty());
      }

      public static Failed refused(int status) {
        return new Failed(Kind.REFUSED, OptionalInt.of(status));
      }

      /**
       * The first digit of the status, if there is one: 4 if the server finds fault with the
       * request, 5 with itself, 3 if it sends the reader to a place where nobody can go.
       */
      public OptionalInt statusClass() {
        return status.isPresent() ? OptionalInt.of(status.getAsInt() / 100) : status;
      }
    }
  }

  /** Why there is no calendar. The list is closed. */
  enum Kind {
    /** The server was not reached, or the connection broke. */
    NO_NETWORK,
    /** There was no whole answer in time. */
    TIMEOUT,
    /** No secure connection could be agreed on, most often because of the certificate. */
    NOT_TRUSTED,
    /** The server answered with another status than those that have a kind of their own. */
    REFUSED,
    /** There is nothing at the address, or no longer (404, 410). */
    NOT_FOUND,
    /** The file is larger than what is read. */
    TOO_LARGE,
    /** The server sent the reader from {@code https} to {@code http}, which was not followed. */
    LEFT_HTTPS,
    /** The server sent the reader on and on. */
    TOO_MANY_REDIRECTS,
    /** There is an answer, which is no calendar: the page of a login, for example. */
    NOT_A_CALENDAR
  }

  /** Asks, and waits for the answer. Never on the thread of the interface. */
  Answer fetch(Request request);
}
