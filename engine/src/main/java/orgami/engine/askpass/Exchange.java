package orgami.engine.askpass;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * What {@link Main} and the orgami that waits for it say to each other, once for each connection:
 * the question, then the answer. Both are of the same build, so nothing tells a version.
 *
 * <p>The arrays that hold an answer here are cleared before a method returns or fails.
 */
public final class Exchange {
  /** The variable that has the path of the socket. */
  public static final String SOCKET = "ORGAMI_ASKPASS_SOCKET";

  /** The variable that has the word of the run. */
  public static final String WORD = "ORGAMI_ASKPASS_WORD";

  /** In bytes; no question and no answer comes near. */
  private static final int MAX_LENGTH = 64 * 1024;

  /** In place of a length. */
  private static final int NONE = -1;

  /**
   * What ssh asks.
   *
   * @param word that of the run of git, by which orgami knows that the question is from it
   * @param prompt what ssh says of the kind of the question in {@code SSH_ASKPASS_PROMPT}; may be
   *     empty
   * @param text the words of ssh
   */
  public record Request(String word, String prompt, String text) {
    /** Shows neither the word nor the text. */
    @Override
    public String toString() {
      return "Request[prompt=" + prompt.length() + ", text=" + text.length() + "]";
    }
  }

  private Exchange() {}

  /** Sends a question. */
  public static void ask(SocketChannel channel, Request request) throws IOException {
    for (String field : new String[] {request.word(), request.prompt(), request.text()}) {
      send(channel, field.getBytes(StandardCharsets.UTF_8));
    }
  }

  /**
   * Waits for a question.
   *
   * @throws IOException also if what comes is none
   */
  public static Request question(SocketChannel channel) throws IOException {
    return new Request(text(channel), text(channel), text(channel));
  }

  /** Sends an answer, or that there is none. The array stays the caller's, who clears it. */
  public static void answer(SocketChannel channel, Optional<char[]> answer) throws IOException {
    if (answer.isEmpty()) {
      write(channel, ByteBuffer.allocate(Integer.BYTES).putInt(NONE).flip());
      return;
    }
    ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(answer.get()));
    byte[] bytes = new byte[encoded.remaining()];
    encoded.get(bytes);
    Arrays.fill(encoded.array(), (byte) 0);
    send(channel, bytes);
  }

  /**
   * Waits for the answer.
   *
   * @return its bytes in UTF-8, for the caller to clear; nothing if there is none
   */
  static Optional<byte[]> reply(SocketChannel channel) throws IOException {
    int length = length(channel);
    return length == NONE ? Optional.empty() : Optional.of(read(channel, length));
  }

  private static String text(SocketChannel channel) throws IOException {
    int length = length(channel);
    if (length == NONE) {
      throw new IOException("no text");
    }
    return new String(read(channel, length), StandardCharsets.UTF_8);
  }

  private static int length(SocketChannel channel) throws IOException {
    int length = ByteBuffer.wrap(read(channel, Integer.BYTES)).getInt();
    if (length < NONE || length > MAX_LENGTH) {
      throw new IOException("not a length");
    }
    return length;
  }

  private static byte[] read(SocketChannel channel, int length) throws IOException {
    ByteBuffer buffer = ByteBuffer.allocate(length);
    while (buffer.hasRemaining()) {
      if (channel.read(buffer) < 0) {
        Arrays.fill(buffer.array(), (byte) 0);
        throw new EOFException();
      }
    }
    return buffer.array();
  }

  /** Clears the bytes. */
  private static void send(SocketChannel channel, byte[] bytes) throws IOException {
    ByteBuffer buffer = ByteBuffer.allocate(Integer.BYTES + bytes.length);
    buffer.putInt(bytes.length).put(bytes).flip();
    Arrays.fill(bytes, (byte) 0);
    if (buffer.limit() > Integer.BYTES + MAX_LENGTH) {
      throw new IOException("too long");
    }
    try {
      write(channel, buffer);
    } finally {
      Arrays.fill(buffer.array(), (byte) 0);
    }
  }

  private static void write(SocketChannel channel, ByteBuffer buffer) throws IOException {
    while (buffer.hasRemaining()) {
      channel.write(buffer);
    }
  }
}
