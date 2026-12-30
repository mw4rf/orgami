package orgami.store;

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import orgami.store.JournalRecord.Abort;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Commit;
import orgami.store.JournalRecord.PairMember;
import orgami.store.JournalRecord.PairSettled;
import orgami.store.JournalRecord.Relocation;
import orgami.store.JournalRecord.Unconfirmed;
import orgami.store.JournalRecord.What;

/**
 * The bytes of a journal segment: records one after the other, numbers in big-endian order.
 *
 * <pre>
 * record      = length of payload (4 bytes, never 0)
 *               SHA-256 of length and payload (32 bytes)
 *               payload
 * payload     = version (1 byte: 1)
 *               type (1 byte: 1 begin, 2 commit, 3 abort, 4 begin of a creation or of a member
 *                     of a pair, 5 unconfirmed, 6 pair settled, 7 begin of a relocation)
 *               transaction (16 bytes)
 *               time (seconds: 8 bytes; nanoseconds: 4 bytes)
 *               for a begin: text operation, text path, fingerprint before, fingerprint after,
 *                            number of edits (4 bytes), edits
 *               for type 4, then: creation (1 byte: 0 or 1), member (1 byte: 0 none, 1 first,
 *                            2 second), and for a member: pair (16 bytes), text path of the other
 *               for type 7, then: what (1 byte: 0 file, 1 folder, 2 new folder, 3 removed
 *                            folder), text path of the new place
 * text        = length in bytes (4 bytes), UTF-8
 * fingerprint = size (8 bytes), SHA-256 (32 bytes)
 * edit        = start (4 bytes), end (4 bytes), length (4 bytes), replacement
 * </pre>
 */
final class JournalFormat {
  private static final byte VERSION = 1;
  private static final byte BEGIN = 1;
  private static final byte COMMIT = 2;
  private static final byte ABORT = 3;
  private static final byte BEGIN_SPECIAL = 4;
  private static final byte UNCONFIRMED = 5;
  private static final byte PAIR_SETTLED = 6;
  private static final byte BEGIN_RELOCATION = 7;
  private static final int LENGTH_BYTES = 4;
  private static final int HEADER = LENGTH_BYTES + Fingerprint.HASH_BYTES;

  /**
   * What a segment holds.
   *
   * @param records the readable records, up to the first that is not
   * @param damagedAt where the first unreadable record starts, if there is one
   */
  record Segment(List<JournalRecord> records, OptionalInt damagedAt) {}

  private JournalFormat() {}

  static byte[] encode(JournalRecord record) {
    ByteArrayOutputStream payload = new ByteArrayOutputStream();
    payload.write(VERSION);
    payload.write(
        switch (record) {
          case Begin begin when begin.relocation().isPresent() -> BEGIN_RELOCATION;
          case Begin begin -> isSpecial(begin) ? BEGIN_SPECIAL : BEGIN;
          case Commit commit -> COMMIT;
          case Abort abort -> ABORT;
          case Unconfirmed unconfirmed -> UNCONFIRMED;
          case PairSettled settled -> PAIR_SETTLED;
        });
    putId(payload, record.transaction());
    putLong(payload, record.time().getEpochSecond());
    putInt(payload, record.time().getNano());
    if (record instanceof Begin begin) {
      putBytes(payload, begin.operation().getBytes(StandardCharsets.UTF_8));
      putBytes(payload, begin.file().toString().getBytes(StandardCharsets.UTF_8));
      putFingerprint(payload, begin.before());
      putFingerprint(payload, begin.after());
      putInt(payload, begin.inverse().size());
      for (ByteEdit edit : begin.inverse()) {
        putInt(payload, edit.start());
        putInt(payload, edit.end());
        putBytes(payload, edit.replacement());
      }
      if (begin.relocation().isPresent()) {
        payload.write(begin.relocation().get().what().ordinal());
        putBytes(
            payload, begin.relocation().get().to().toString().getBytes(StandardCharsets.UTF_8));
      } else if (isSpecial(begin)) {
        payload.write(begin.creation() ? 1 : 0);
        payload.write(begin.pair().map(member -> member.first() ? 1 : 2).orElse(0));
        begin
            .pair()
            .ifPresent(member -> {
              putId(payload, member.pair());
              putBytes(payload, member.other().toString().getBytes(StandardCharsets.UTF_8));
            });
      }
    }
    byte[] body = payload.toByteArray();
    byte[] length = ByteBuffer.allocate(LENGTH_BYTES).putInt(body.length).array();
    return ByteBuffer.allocate(HEADER + body.length)
        .put(length)
        .put(Fingerprint.sha256(length, body))
        .put(body)
        .array();
  }

  private static boolean isSpecial(Begin begin) {
    return begin.creation() || begin.pair().isPresent();
  }

  /** Reads a segment up to its end or to the first record that is torn, damaged or unknown. */
  static Segment decode(byte[] segment) {
    List<JournalRecord> records = new ArrayList<>();
    int position = 0;
    while (position < segment.length) {
      byte[] payload = payloadAt(segment, position);
      if (payload == null) {
        return new Segment(records, OptionalInt.of(position));
      }
      try {
        records.add(decodePayload(ByteBuffer.wrap(payload)));
      } catch (BufferUnderflowException | IllegalArgumentException | DateTimeException e) {
        return new Segment(records, OptionalInt.of(position));
      }
      position += HEADER + payload.length;
    }
    return new Segment(records, OptionalInt.empty());
  }

  /** Returns the payload of the record that starts here, or null if it is not intact. */
  private static byte[] payloadAt(byte[] segment, int position) {
    if (segment.length - position < HEADER) {
      return null;
    }
    int length = ByteBuffer.wrap(segment).getInt(position);
    int start = position + HEADER;
    // A tail of zeros is no record: hence no empty payload.
    if (length <= 0 || length > segment.length - start) {
      return null;
    }
    byte[] payload = Arrays.copyOfRange(segment, start, start + length);
    byte[] expected = Arrays.copyOfRange(segment, position + LENGTH_BYTES, start);
    byte[] lengthBytes = Arrays.copyOfRange(segment, position, position + LENGTH_BYTES);
    return Arrays.equals(expected, Fingerprint.sha256(lengthBytes, payload)) ? payload : null;
  }

  private static JournalRecord decodePayload(ByteBuffer in) {
    if (in.get() != VERSION) {
      throw new IllegalArgumentException("unknown version");
    }
    byte type = in.get();
    UUID transaction = getId(in);
    Instant time = Instant.ofEpochSecond(in.getLong(), in.getInt());
    JournalRecord record =
        switch (type) {
          case BEGIN -> getBegin(transaction, time, in);
          case BEGIN_SPECIAL -> {
            Begin begin = getBegin(transaction, time, in);
            boolean creation = getUpTo(1, in) == 1;
            int member = getUpTo(2, in);
            yield new Begin(
                transaction,
                time,
                begin.operation(),
                begin.file(),
                begin.before(),
                begin.after(),
                begin.inverse(),
                creation,
                member == 0
                    ? Optional.empty()
                    : Optional.of(new PairMember(getId(in), member == 1, Path.of(getText(in)))));
          }
          case BEGIN_RELOCATION -> {
            Begin begin = getBegin(transaction, time, in);
            What what = What.values()[getUpTo(What.values().length - 1, in)];
            yield new Begin(
                transaction,
                time,
                begin.operation(),
                begin.file(),
                begin.before(),
                begin.after(),
                begin.inverse(),
                false,
                Optional.empty(),
                Optional.of(new Relocation(what, Path.of(getText(in)))));
          }
          case COMMIT -> new Commit(transaction, time);
          case ABORT -> new Abort(transaction, time);
          case UNCONFIRMED -> new Unconfirmed(transaction, time);
          case PAIR_SETTLED -> new PairSettled(transaction, time);
          default -> throw new IllegalArgumentException("unknown type");
        };
    if (in.hasRemaining()) {
      throw new IllegalArgumentException("bytes after the record");
    }
    return record;
  }

  private static Begin getBegin(UUID transaction, Instant time, ByteBuffer in) {
    return new Begin(
        transaction,
        time,
        getText(in),
        Path.of(getText(in)),
        getFingerprint(in),
        getFingerprint(in),
        getEdits(in));
  }

  private static int getUpTo(int limit, ByteBuffer in) {
    int value = in.get();
    if (value < 0 || value > limit) {
      throw new IllegalArgumentException("unknown value");
    }
    return value;
  }

  private static UUID getId(ByteBuffer in) {
    return new UUID(in.getLong(), in.getLong());
  }

  private static void putId(ByteArrayOutputStream out, UUID id) {
    putLong(out, id.getMostSignificantBits());
    putLong(out, id.getLeastSignificantBits());
  }

  private static void putInt(ByteArrayOutputStream out, int value) {
    out.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
  }

  private static void putLong(ByteArrayOutputStream out, long value) {
    out.writeBytes(ByteBuffer.allocate(Long.BYTES).putLong(value).array());
  }

  private static void putBytes(ByteArrayOutputStream out, byte[] bytes) {
    putInt(out, bytes.length);
    out.writeBytes(bytes);
  }

  private static void putFingerprint(ByteArrayOutputStream out, Fingerprint fingerprint) {
    putLong(out, fingerprint.size());
    out.writeBytes(HexFormat.of().parseHex(fingerprint.sha256()));
  }

  private static byte[] getBytes(ByteBuffer in, int length) {
    if (length < 0 || length > in.remaining()) {
      throw new BufferUnderflowException();
    }
    byte[] bytes = new byte[length];
    in.get(bytes);
    return bytes;
  }

  private static String getText(ByteBuffer in) {
    return new String(getBytes(in, in.getInt()), StandardCharsets.UTF_8);
  }

  private static Fingerprint getFingerprint(ByteBuffer in) {
    long size = in.getLong();
    return new Fingerprint(size, HexFormat.of().formatHex(getBytes(in, Fingerprint.HASH_BYTES)));
  }

  private static List<ByteEdit> getEdits(ByteBuffer in) {
    int count = in.getInt();
    List<ByteEdit> edits = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int start = in.getInt();
      int end = in.getInt();
      edits.add(new ByteEdit(start, end, getBytes(in, in.getInt())));
    }
    return edits;
  }
}
