package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import orgami.store.JournalRecord.Abort;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Commit;
import orgami.store.JournalRecord.PairMember;
import orgami.store.JournalRecord.PairSettled;
import orgami.store.JournalRecord.Unconfirmed;

class JournalFormatTest {
  private static final Instant TIME = Instant.parse("2026-01-02T03:04:05.123456789Z");
  private static final Begin BEGIN =
      new Begin(
          new UUID(1, 2),
          TIME,
          "set-title",
          Path.of("/org/été.org").toAbsolutePath(),
          Fingerprint.of(WriteSequence.bytes("before")),
          Fingerprint.of(WriteSequence.bytes("after")),
          List.of(
              new ByteEdit(0, 1, WriteSequence.bytes("secret")), new ByteEdit(4, 4, new byte[0])));
  private static final List<JournalRecord> RECORDS =
      List.of(BEGIN, new Commit(new UUID(1, 2), TIME), new Abort(new UUID(-3, 4), Instant.EPOCH));

  @Test
  void recordsAreReadAsWritten() {
    JournalFormat.Segment segment = JournalFormat.decode(encoded(RECORDS));

    assertEquals(RECORDS, segment.records());
    assertEquals(OptionalInt.empty(), segment.damagedAt());
    assertEquals(new JournalFormat.Segment(List.of(), OptionalInt.empty()), decode(new byte[0]));
  }

  @Test
  void creationsPairsAndNotesAreReadAsWritten() {
    UUID pair = new UUID(5, 6);
    List<JournalRecord> records = new ArrayList<>();
    for (boolean creation : new boolean[] {false, true}) {
      for (Optional<PairMember> member :
          List.of(
              Optional.<PairMember>empty(),
              Optional.of(new PairMember(pair, true, Path.of("/org/à.org").toAbsolutePath())),
              Optional.of(new PairMember(pair, false, Path.of("/org/b.org").toAbsolutePath())))) {
        records.add(
            new Begin(
                BEGIN.transaction(),
                TIME,
                "refile",
                BEGIN.file(),
                BEGIN.before(),
                BEGIN.after(),
                BEGIN.inverse(),
                creation,
                member));
      }
    }
    records.add(new Unconfirmed(new UUID(1, 2), TIME));
    records.add(new PairSettled(pair, TIME));

    assertEquals(records, decode(encoded(records)).records());

    byte[] special = JournalFormat.encode(records.get(1));
    byte[] payload = Arrays.copyOfRange(special, 36, special.length);
    String other = Path.of("/org/à.org").toAbsolutePath().toString();
    int flags = payload.length - 16 - 4 - other.getBytes(StandardCharsets.UTF_8).length - 2;
    for (int at : new int[] {flags, flags + 1}) {
      byte[] unknown = payload.clone();
      unknown[at] = 3;
      assertEquals(OptionalInt.of(0), decode(framed(unknown)).damagedAt());
    }
  }

  /** Old journals have these numbers. */
  @Test
  void eachKindOfRelocationKeepsItsNumber() {
    assertEquals(
        List.of("0 FILE", "1 FOLDER", "2 NEW_FOLDER", "3 REMOVED_FOLDER", "4 COPIED_FOLDER"),
        Arrays.stream(JournalRecord.What.values())
            .map(what -> {
              Path to = Path.of("/org/b.org").toAbsolutePath();
              byte[] record =
                  JournalFormat.encode(
                      new Begin(
                          BEGIN.transaction(),
                          TIME,
                          "move-file",
                          BEGIN.file(),
                          BEGIN.before(),
                          BEGIN.before(),
                          List.of(),
                          false,
                          Optional.empty(),
                          Optional.of(new JournalRecord.Relocation(what, to))));
              // Before the length of the path, which comes last.
              int length = to.toString().getBytes(StandardCharsets.UTF_8).length;
              return record[record.length - length - 5] + " " + what;
            })
            .toList());
  }

  @Test
  void relocationsAreReadAsWritten() {
    List<JournalRecord> records = new ArrayList<>();
    for (JournalRecord.What what : JournalRecord.What.values()) {
      records.add(
          new Begin(
              BEGIN.transaction(),
              TIME,
              "move-file",
              BEGIN.file(),
              BEGIN.before(),
              BEGIN.before(),
              List.of(),
              false,
              Optional.empty(),
              Optional.of(
                  new JournalRecord.Relocation(what, Path.of("/org/là/b.org").toAbsolutePath()))));
    }

    assertEquals(records, decode(encoded(records)).records());

    byte[] one = JournalFormat.encode(records.getFirst());
    byte[] payload = Arrays.copyOfRange(one, 36, one.length);
    String to = Path.of("/org/là/b.org").toAbsolutePath().toString();
    payload[payload.length - to.getBytes(StandardCharsets.UTF_8).length - 5] = 5;
    assertEquals(OptionalInt.of(0), decode(framed(payload)).damagedAt());
  }

  @Test
  void segmentCutAnywhereGivesTheWholeRecordsBeforeTheCut() {
    byte[] bytes = encoded(RECORDS);
    for (int length = 0; length < bytes.length; length++) {
      checkReadUpTo(length, Arrays.copyOf(bytes, length), length);
    }
  }

  @Test
  void anyDamagedByteEndsTheReadingAtItsRecord() {
    byte[] bytes = encoded(RECORDS);
    for (int position = 0; position < bytes.length; position++) {
      for (int mask : new int[] {1, 0x80, 0xff}) {
        byte[] damaged = bytes.clone();
        damaged[position] ^= (byte) mask;
        checkReadUpTo(position, damaged, position);
      }
    }
  }

  @Test
  void tailNeverWrittenIsNoRecord() {
    byte[] bytes = encoded(RECORDS);
    for (int length : new int[] {1, 36, 37, 500}) {
      byte[] zeros = Arrays.copyOf(bytes, bytes.length + length);
      JournalFormat.Segment segment = decode(zeros);
      assertEquals(RECORDS, segment.records());
      assertEquals(OptionalInt.of(bytes.length), segment.damagedAt());
    }
  }

  /** The records that end at or before {@code intact} are read, and nothing else. */
  private static void checkReadUpTo(int intact, byte[] bytes, int point) {
    int count = 0;
    int end = 0;
    while (count < RECORDS.size()
        && end + JournalFormat.encode(RECORDS.get(count)).length <= intact) {
      end += JournalFormat.encode(RECORDS.get(count)).length;
      count++;
    }
    JournalFormat.Segment segment = decode(bytes);
    assertEquals(RECORDS.subList(0, count), segment.records(), "at " + point);
    assertEquals(
        end == bytes.length ? OptionalInt.empty() : OptionalInt.of(end),
        segment.damagedAt(),
        "at " + point);
  }

  @Test
  void intactRecordOfAnotherVersionIsNotGuessed() {
    byte[] commit = JournalFormat.encode(RECORDS.get(1));
    byte[] payload = Arrays.copyOfRange(commit, 36, commit.length);
    payload[0] = 2;
    assertEquals(OptionalInt.of(0), decode(framed(payload)).damagedAt());

    payload[0] = 1;
    assertEquals(List.of(RECORDS.get(1)), decode(framed(payload)).records());
    payload[1] = 9;
    assertEquals(OptionalInt.of(0), decode(framed(payload)).damagedAt());
    payload[1] = 2;
    assertEquals(
        OptionalInt.of(0), decode(framed(Arrays.copyOf(payload, payload.length + 1))).damagedAt());
    assertEquals(OptionalInt.of(0), decode(framed(Arrays.copyOf(payload, 5))).damagedAt());
  }

  private static byte[] framed(byte[] payload) {
    byte[] length = ByteBuffer.allocate(4).putInt(payload.length).array();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes(length);
    out.writeBytes(Fingerprint.sha256(length, payload));
    out.writeBytes(payload);
    return out.toByteArray();
  }

  @Test
  void textOfRecordsHoldsNoContent() {
    assertFalse(BEGIN.toString().contains("secret"), BEGIN::toString);
  }

  @Test
  void editsApplyToTheOriginalPositions() {
    List<ByteEdit> edits =
        List.of(
            new ByteEdit(0, 0, WriteSequence.bytes("<")),
            new ByteEdit(1, 3, new byte[0]),
            new ByteEdit(3, 4, WriteSequence.bytes("long")),
            new ByteEdit(6, 6, WriteSequence.bytes(">")));

    assertArrayEquals(
        WriteSequence.bytes("<alongef>"), ByteEdit.apply(edits, WriteSequence.bytes("abcdef")));
    for (List<ByteEdit> wrong :
        List.of(
            edits.reversed(),
            List.of(new ByteEdit(6, 7, new byte[0])),
            List.of(new ByteEdit(0, 3, new byte[0]), new ByteEdit(2, 4, new byte[0])))) {
      IllegalArgumentException error =
          assertThrows(
              IllegalArgumentException.class,
              () -> ByteEdit.apply(wrong, WriteSequence.bytes("abcdef")));
      assertFalse(error.getMessage().contains("long"), error::getMessage);
    }
    assertThrows(IllegalArgumentException.class, () -> new ByteEdit(3, 2, new byte[0]));
  }

  private static JournalFormat.Segment decode(byte[] bytes) {
    return JournalFormat.decode(bytes);
  }

  private static byte[] encoded(List<JournalRecord> records) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    records.forEach(entry -> out.writeBytes(JournalFormat.encode(entry)));
    return out.toByteArray();
  }
}
