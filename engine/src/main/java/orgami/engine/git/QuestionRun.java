package orgami.engine.git;

import java.io.Closeable;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import orgami.engine.askpass.Exchange;
import orgami.engine.git.Questions.Kind;
import orgami.engine.git.Questions.Question;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.QuestionFiles;

/**
 * The questions of one run of git: a socket and a word of its own, from the start of git to its
 * end. One connection at a time is served.
 */
final class QuestionRun implements AutoCloseable {
  private static final Log LOG = Log.of(QuestionRun.class);

  /** How long a program may take to say its question: another one must not wait behind it. */
  private static final Duration LONGEST_REQUEST = Duration.ofSeconds(5);

  /** How long what is shown has to go, once nobody waits for the answer. */
  private static final Duration LONGEST_END = Duration.ofSeconds(2);

  private final Questions questions;
  private final QuestionFiles files;
  private final Path program;
  private final Path socket;
  private final String word;
  private final ServerSocketChannel server;
  private final Thread thread;

  // Guarded by this.
  private SocketChannel current;
  private boolean closed;

  QuestionRun(Questions questions, QuestionFiles files, Path program) throws IOException {
    this.questions = questions;
    this.files = files;
    this.program = program;
    byte[] random = new byte[32];
    new SecureRandom().nextBytes(random);
    this.word = HexFormat.of().formatHex(random);
    this.socket = files.newSocket();
    this.server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
    try {
      server.bind(UnixDomainSocketAddress.of(socket));
      files.protect(socket);
    } catch (IOException | RuntimeException e) {
      server.close();
      files.remove(socket);
      throw e;
    }
    this.thread = Thread.ofPlatform().daemon().name("git-questions").start(this::serve);
  }

  /** Tells git, and through it ssh, how to ask. */
  void addTo(Map<String, String> environment) {
    environment.put("SSH_ASKPASS", program.toString());
    environment.put(Exchange.SOCKET, socket.toString());
    environment.put(Exchange.WORD, word);
  }

  /** Withdraws what is being asked and deletes the socket. Does nothing the second time. */
  @Override
  public void close() {
    synchronized (this) {
      if (closed) {
        return;
      }
      closed = true;
      close(server);
      if (current != null) {
        close(current);
      }
    }
    try {
      thread.join(LONGEST_END);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    files.remove(socket);
    questions.ended(this);
  }

  private void serve() {
    while (true) {
      try (SocketChannel channel = server.accept()) {
        synchronized (this) {
          if (closed) {
            return;
          }
          current = channel;
        }
        serve(channel);
      } catch (ClosedChannelException e) {
        if (!server.isOpen()) {
          return;
        }
      } catch (IOException e) {
        // The program is gone, or it was not ours.
        if (!server.isOpen()) {
          return;
        }
      }
    }
  }

  private void serve(SocketChannel channel) throws IOException {
    AtomicBoolean over = new AtomicBoolean();
    CompletableFuture.delayedExecutor(LONGEST_REQUEST.toMillis(), TimeUnit.MILLISECONDS)
        .execute(() -> {
          if (over.compareAndSet(false, true)) {
            close(channel);
          }
        });
    Exchange.Request request = Exchange.question(channel);
    if (!over.compareAndSet(false, true)) {
      return;
    }
    if (!MessageDigest.isEqual(bytes(word), bytes(request.word()))) {
      questions.refuse();
      Exchange.answer(channel, Optional.empty());
      return;
    }
    Question question =
        new Question(Questions.kindOf(request.prompt(), request.text()), request.text());
    Thread asking =
        Thread.ofPlatform().daemon().name("git-question").start(() -> answer(channel, question));
    awaitEnd(channel);
    // Either the answer was given, or nobody waits for it.
    asking.interrupt();
    try {
      asking.join();
    } catch (InterruptedException e) {
      // Nothing interrupts this thread.
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Waits until one of the two sides has closed the connection. The other one says nothing more.
   */
  private static void awaitEnd(SocketChannel channel) {
    try {
      while (channel.read(ByteBuffer.allocate(1)) >= 0) {
        // Not for us.
      }
    } catch (IOException e) {
      // Closed here.
    }
  }

  private void answer(SocketChannel channel, Question question) {
    Optional<char[]> answer = Optional.empty();
    try {
      answer = questions.ask(question);
      Exchange.answer(
          channel, question.kind() == Kind.CONFIRM ? answer.map(_ -> "yes".toCharArray()) : answer);
    } catch (InterruptedException | IOException e) {
      // Nobody waits any more.
    } catch (RuntimeException e) {
      LOG.error("a question could not be asked: {0}", LogValue.type(e));
    } finally {
      answer.ifPresent(characters -> Arrays.fill(characters, '\0'));
      close(channel);
    }
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static void close(Closeable closeable) {
    try {
      closeable.close();
    } catch (IOException e) {
      // It is of no use any more.
    }
  }
}
