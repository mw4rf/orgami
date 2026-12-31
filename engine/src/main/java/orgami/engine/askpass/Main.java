package orgami.engine.askpass;

import java.io.IOException;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.SocketChannel;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What {@code SSH_ASKPASS} names during a run of git (plan/M15.md, T03). ssh gives its question as
 * the first argument, and reads the answer from the standard output. The status is 0 with an
 * answer; without one it is 1, and nothing is printed: orgami is gone, refused, or has no answer.
 */
public final class Main {
  private Main() {}

  public static void main(String[] arguments) {
    Optional<byte[]> answer = ask(arguments, System.getenv());
    answer.ifPresent(bytes -> {
      System.out.write(bytes, 0, bytes.length);
      Arrays.fill(bytes, (byte) 0);
      System.out.write('\n');
      System.out.flush();
    });
    System.exit(answer.isPresent() ? 0 : 1);
  }

  private static Optional<byte[]> ask(String[] arguments, Map<String, String> environment) {
    String socket = environment.get(Exchange.SOCKET);
    String word = environment.get(Exchange.WORD);
    if (socket == null || word == null) {
      return Optional.empty();
    }
    String prompt = Objects.requireNonNullElse(environment.get("SSH_ASKPASS_PROMPT"), "");
    String text = arguments.length == 0 ? "" : arguments[0];
    try (SocketChannel channel = SocketChannel.open(UnixDomainSocketAddress.of(socket))) {
      Exchange.ask(channel, new Exchange.Request(word, prompt, text));
      return Exchange.reply(channel);
    } catch (IOException | IllegalArgumentException | UnsupportedOperationException e) {
      return Optional.empty();
    }
  }
}
