package orgami.engine.calendars;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.calendars.Address.Refusal;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Fetch.Answer.NotChanged;
import orgami.engine.calendars.Fetch.Kind;
import orgami.engine.calendars.Fetch.Request;
import orgami.engine.calendars.HttpFetch.Limits;
import orgami.store.Log;

/** The fetch against a server of the JDK on the loopback interface, with invented calendars. */
@Timeout(60)
class HttpFetchTest {
  private static final String CALENDAR =
      "BEGIN:VCALENDAR\r\nX-WR-CALNAME:markedname\r\nEND:VCALENDAR\r\n";
  private static final int LIMIT = 1000;
  private static final Limits LIMITS =
      new Limits(Duration.ofSeconds(20), Duration.ofSeconds(30), LIMIT);

  /** Each is in an address, a header or a body of these tests, and nowhere else. */
  private static final List<String> SECRETS =
      List.of("marked", "127.0.0.1", "localhost", "http://", "https://");

  /** A request as the server saw it. */
  private record Seen(String method, String path, Map<String, List<String>> headers) {}

  private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
  private final List<Seen> seen = new CopyOnWriteArrayList<>();
  private final List<String> logged = new CopyOnWriteArrayList<>();
  private final HttpFetch fetch = new HttpFetch("orgami/1.2.3", LIMITS);
  private HttpServer server;

  @BeforeEach
  void start() throws IOException {
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(threads);
    server.start();
  }

  @AfterEach
  void stop() {
    fetch.close();
    server.stop(0);
    threads.shutdownNow();
    Log.sendTo(Optional.empty());
    for (String line : logged) {
      assertTellsNothing(line);
    }
  }

  private static void assertTellsNothing(String text) {
    for (String secret : SECRETS) {
      assertFalse(text.contains(secret), text);
    }
  }

  private void serve(String path, HttpHandler handler) {
    server.createContext(
        path,
        exchange -> {
          seen.add(
              new Seen(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().toString(),
                  Map.copyOf(exchange.getRequestHeaders())));
          try (exchange) {
            handler.handle(exchange);
          }
        });
  }

  private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
    exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
    exchange.getResponseBody().write(body);
  }

  private static HttpHandler answering(int status, String body) {
    return exchange -> send(exchange, status, body.getBytes(UTF_8));
  }

  private Address address(String path) {
    return AddressTest.accepted("http://127.0.0.1:" + server.getAddress().getPort() + path, true);
  }

  /** Fetches, and checks that the answer tells nothing of the address or of the calendar. */
  private Answer fetched(Request request) {
    Answer answer = fetch.fetch(request);
    assertTellsNothing(answer.toString());
    assertTellsNothing(request.toString());
    return answer;
  }

  private Answer fetched(String path) {
    return fetched(Request.first(address(path)));
  }

  @Test
  void aFreshAnswerHasTheBytesAndWhatTheServerSaysOfThem() {
    serve(
        "/marked.ics",
        exchange -> {
          exchange.getResponseHeaders().set("ETag", "\"markedtag\"");
          exchange.getResponseHeaders().set("Last-Modified", "Fri, 01 Jan 2027 08:00:00 GMT");
          send(exchange, 200, CALENDAR.getBytes(UTF_8));
        });

    Fresh fresh = assertInstanceOf(Fresh.class, fetched("/marked.ics?key=marked"));

    assertArrayEquals(CALENDAR.getBytes(UTF_8), fresh.bytes());
    assertEquals(Optional.of("\"markedtag\""), fresh.entityTag());
    assertEquals(Optional.of("Fri, 01 Jan 2027 08:00:00 GMT"), fresh.lastModified());
    assertEquals("GET", seen.getFirst().method());
    assertEquals("/marked.ics?key=marked", seen.getFirst().path());
  }

  @Test
  void theSecondRequestIsConditionalAndTheAnswerMayBeThatNothingChanged() {
    String date = "Fri, 01 Jan 2027 08:00:00 GMT";
    serve(
        "/marked.ics",
        exchange -> {
          exchange.getResponseHeaders().set("ETag", "\"markedtag\"");
          exchange.getResponseHeaders().set("Last-Modified", date);
          boolean known = exchange.getRequestHeaders().containsKey("If-None-Match");
          send(exchange, known ? 304 : 200, known ? new byte[0] : CALENDAR.getBytes(UTF_8));
        });
    Address address = address("/marked.ics");

    Fresh fresh = assertInstanceOf(Fresh.class, fetched(Request.first(address)));
    Answer second = fetched(new Request(address, fresh.entityTag(), fresh.lastModified()));

    assertEquals(new NotChanged(), second);
    assertFalse(seen.get(0).headers().containsKey("If-none-match"));
    assertFalse(seen.get(0).headers().containsKey("If-modified-since"));
    assertEquals(List.of("\"markedtag\""), seen.get(1).headers().get("If-none-match"));
    assertEquals(List.of(date), seen.get(1).headers().get("If-modified-since"));
  }

  @Test
  void notChangedIsNoAnswerToAFirstRequest() {
    serve("/marked.ics", answering(304, ""));

    assertEquals(Failed.refused(304), fetched("/marked.ics"));
  }

  @Test
  void whatCannotBeAHeaderIsNotSent() {
    serve("/marked.ics", answering(200, CALENDAR));

    Answer answer =
        fetched(
            new Request(address("/marked.ics"), Optional.of("a\r\nb: c"), Optional.of("marké")));

    assertInstanceOf(Fresh.class, answer);
    assertFalse(seen.getFirst().headers().containsKey("If-none-match"));
    assertFalse(seen.getFirst().headers().containsKey("If-modified-since"));
  }

  @Test
  void noHeaderTellsOfTheUserOrOfTheMachine() {
    serve(
        "/marked.ics",
        exchange -> {
          exchange.getResponseHeaders().set("Set-Cookie", "marked=1; Path=/");
          send(exchange, 200, CALENDAR.getBytes(UTF_8));
        });
    Address address = address("/marked.ics");

    fetched(Request.first(address));
    fetched(new Request(address, Optional.of("\"a\""), Optional.of("b")));

    Map<String, String> always =
        Map.of(
            "Host", "127.0.0.1:" + server.getAddress().getPort(),
            "User-agent", "orgami/1.2.3",
            "Accept-encoding", "gzip");
    assertEquals(always, headers(seen.get(0)));
    Map<String, String> second = new HashMap<>(always);
    second.putAll(Map.of("If-none-match", "\"a\"", "If-modified-since", "b"));
    assertEquals(second, headers(seen.get(1)));
  }

  private static Map<String, String> headers(Seen request) {
    return request.headers().entrySet().stream()
        .collect(
            Collectors.toMap(Map.Entry::getKey, header -> String.join(" | ", header.getValue())));
  }

  @ParameterizedTest
  @CsvSource({
    "400, REFUSED, 4",
    "401, REFUSED, 4",
    "403, REFUSED, 4",
    "500, REFUSED, 5",
    "503, REFUSED, 5",
    "302, REFUSED, 3",
    "404, NOT_FOUND, 0",
    "410, NOT_FOUND, 0",
    "204, NOT_A_CALENDAR, 0",
  })
  void aStatusIsAKindOfFailure(int status, Kind kind, int statusClass) {
    serve("/marked.ics", answering(status, status == 204 ? "" : CALENDAR));

    Failed failed = assertInstanceOf(Failed.class, fetched("/marked.ics"));

    boolean refused = kind == Kind.REFUSED;
    assertEquals(kind, failed.kind());
    assertEquals(refused ? OptionalInt.of(status) : OptionalInt.empty(), failed.status());
    assertEquals(refused ? OptionalInt.of(statusClass) : OptionalInt.empty(), failed.statusClass());
    assertEquals(1, logged.size());
  }

  /** The limit is for the whole answer: the client's own would end with the headers. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aSlowAnswerIsGivenUp(boolean headersFirst) {
    CountDownLatch end = new CountDownLatch(1);
    serve(
        "/marked.ics",
        exchange -> {
          if (headersFirst) {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("BEGIN".getBytes(UTF_8));
            exchange.getResponseBody().flush();
          }
          await(end);
        });
    Limits limits = new Limits(Duration.ofSeconds(20), Duration.ofMillis(300), LIMIT);

    try (HttpFetch hasty = new HttpFetch("orgami/1.2.3", limits)) {
      assertEquals(Failed.of(Kind.TIMEOUT), hasty.fetch(Request.first(address("/marked.ics"))));
    } finally {
      end.countDown();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void anInterruptedThreadGetsAnAnswerAndStaysInterrupted() {
    CountDownLatch end = new CountDownLatch(1);
    serve("/marked.ics", _ -> await(end));

    Thread.currentThread().interrupt();
    Answer answer = fetched("/marked.ics");

    assertTrue(Thread.interrupted());
    assertEquals(Failed.of(Kind.TIMEOUT), answer);
    end.countDown();
  }

  @Test
  void aBodyOfTheLimitIsReadWhole() {
    String body = CALENDAR + "\n".repeat(LIMIT - CALENDAR.length());
    serve("/marked.ics", answering(200, body));

    assertEquals(LIMIT, assertInstanceOf(Fresh.class, fetched("/marked.ics")).bytes().length);

    serve("/marked-longer.ics", answering(200, body + "\n"));
    assertEquals(Failed.of(Kind.TOO_LARGE), fetched("/marked-longer.ics"));
  }

  @Test
  void aBodyOverTheLimitIsNotReadToItsEnd() throws Exception {
    int pieces = 1000;
    byte[] piece = new byte[64 * 1024];
    Arrays.fill(piece, (byte) '\n');
    CompletableFuture<Integer> sent = new CompletableFuture<>();
    serve(
        "/marked.ics",
        exchange -> {
          int count = 0;
          try {
            exchange.sendResponseHeaders(200, 0);
            for (; count < pieces; count++) {
              exchange.getResponseBody().write(piece);
            }
          } finally {
            sent.complete(count);
          }
        });

    assertEquals(Failed.of(Kind.TOO_LARGE), fetched("/marked.ics"));

    int count = sent.get(30, TimeUnit.SECONDS);
    assertTrue(count < pieces, () -> "the server could send all its " + count + " pieces");
  }

  @Test
  void theBodyOfAFailureIsNotReadEither() {
    CountDownLatch end = new CountDownLatch(1);
    serve(
        "/marked.ics",
        exchange -> {
          exchange.sendResponseHeaders(403, 0);
          exchange.getResponseBody().write(CALENDAR.getBytes(UTF_8));
          exchange.getResponseBody().flush();
          await(end);
        });

    assertEquals(Failed.refused(403), fetched("/marked.ics"));
    end.countDown();
  }

  @Test
  void aBrokenAnswerIsAFailureOfTheNetwork() {
    serve(
        "/marked.ics",
        exchange -> {
          exchange.sendResponseHeaders(200, 500);
          exchange.getResponseBody().write(CALENDAR.getBytes(UTF_8));
          exchange.getResponseBody().flush();
          throw new IOException("the connection is closed");
        });

    assertEquals(Failed.of(Kind.NO_NETWORK), fetched("/marked.ics"));
  }

  private static byte[] compressed(byte[] content) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (OutputStream output = new GZIPOutputStream(bytes)) {
      output.write(content);
    }
    return bytes.toByteArray();
  }

  private void serveCompressed(String path, byte[] body) {
    serve(
        path,
        exchange -> {
          exchange.getResponseHeaders().set("Content-Encoding", "gzip");
          send(exchange, 200, body);
        });
  }

  @Test
  void aCompressedAnswerIsDecompressed() throws IOException {
    serveCompressed("/marked.ics", compressed(CALENDAR.getBytes(UTF_8)));

    Fresh fresh = assertInstanceOf(Fresh.class, fetched("/marked.ics"));

    assertArrayEquals(CALENDAR.getBytes(UTF_8), fresh.bytes());
  }

  @Test
  void theLimitHoldsForTheDecompressedBodyWhichIsNotDecompressedToItsEnd() throws IOException {
    byte[] body = compressed(new byte[500_000]);
    assertTrue(body.length < LIMIT);
    // Without its end: whoever decompresses it all finds it damaged.
    serveCompressed("/marked.ics", Arrays.copyOf(body, body.length - 20));

    assertEquals(Failed.of(Kind.TOO_LARGE), fetched("/marked.ics"));
  }

  @Test
  void aDamagedCompressedBodyIsNoCalendar() {
    serveCompressed("/marked.ics", CALENDAR.getBytes(UTF_8));

    assertEquals(Failed.of(Kind.NOT_A_CALENDAR), fetched("/marked.ics"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "<!DOCTYPE html>\n<title>marked</title>", "BEGIN:VCARD", "\uFEFF"})
  void anotherBodyIsNoCalendar(String body) {
    serve("/marked.ics", answering(200, body));

    assertEquals(Failed.of(Kind.NOT_A_CALENDAR), fetched("/marked.ics"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "\uFEFF", "\r\n \t\n", "\uFEFF\r\n\r\n"})
  void aCalendarMayBeginAfterAMarkAndBlankLines(String before) {
    assertTrue(HttpFetch.beginsAsCalendar((before + CALENDAR).getBytes(UTF_8)));
    assertTrue(HttpFetch.beginsAsCalendar((before + "begin:vcalendar").getBytes(UTF_8)));
    assertFalse(HttpFetch.beginsAsCalendar((before + "x" + CALENDAR).getBytes(UTF_8)));
    assertFalse(HttpFetch.beginsAsCalendar((before + "BEGIN:VCAL").getBytes(UTF_8)));
  }

  /** {@code /hop5} leads to {@code /hop4} and so on; {@code /hop0} is the calendar. */
  private void serveHops(int most) {
    serve("/hop0", answering(200, CALENDAR));
    for (int hop = 1; hop <= most; hop++) {
      String next = "hop" + (hop - 1);
      int status = List.of(301, 302, 303, 307, 308).get(hop % 5);
      serve(
          "/hop" + hop,
          exchange -> {
            exchange.getResponseHeaders().set("Location", next);
            send(exchange, status, "marked".getBytes(UTF_8));
          });
    }
  }

  @Test
  void fiveRedirectsAreFollowedAndNotSix() {
    serveHops(6);

    assertInstanceOf(Fresh.class, fetched("/hop5"));
    assertEquals(6, seen.size());

    seen.clear();
    assertEquals(Failed.of(Kind.TOO_MANY_REDIRECTS), fetched("/hop6"));
    assertEquals(6, seen.size());
    assertFalse(seen.stream().anyMatch(request -> request.path().equals("/hop0")));
  }

  @Test
  void aConditionGoesWithARedirect() {
    serveHops(1);

    fetched(new Request(address("/hop1"), Optional.of("\"a\""), Optional.empty()));

    assertEquals(List.of("\"a\""), seen.get(1).headers().get("If-none-match"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ftp://example.org/marked", "http://marked:word@localhost/", "a b"})
  void aRedirectToNowhereIsARefusal(String location) {
    serve(
        "/marked.ics",
        exchange -> {
          exchange.getResponseHeaders().set("Location", location);
          send(exchange, 302, new byte[0]);
        });

    assertEquals(Failed.refused(302), fetched("/marked.ics"));
    assertEquals(1, seen.size());
  }

  @Test
  void aClosedPortIsAFailureOfTheNetwork() {
    Address address = address("/marked.ics");
    server.stop(0);

    assertEquals(Failed.of(Kind.NO_NETWORK), fetched(Request.first(address)));
    assertEquals(List.of("calendar " + address.key() + ": not fetched, NO_NETWORK"), logged);
  }

  /**
   * Not reached over http on the loopback interface: the two decisions are tested by themselves.
   */
  @Test
  void leavingHttpsIsAKindOfItsOwn() {
    assertEquals(Failed.of(Kind.LEFT_HTTPS), HttpFetch.notFollowed(Refusal.HTTP_NOT_ALLOWED, 302));
    assertEquals(Failed.refused(301), HttpFetch.notFollowed(Refusal.OTHER_SCHEME, 301));
  }

  @Test
  void theKindOfAnExceptionIsToldByItsClassAndItsCauses() {
    assertEquals(Kind.TIMEOUT, HttpFetch.kindOf(new HttpTimeoutException("marked")));
    assertEquals(Kind.TIMEOUT, HttpFetch.kindOf(new HttpConnectTimeoutException("marked")));
    assertEquals(Kind.NOT_TRUSTED, HttpFetch.kindOf(new SSLHandshakeException("marked")));
    assertEquals(
        Kind.NOT_TRUSTED, HttpFetch.kindOf(new IOException(new SSLPeerUnverifiedException("a"))));
    assertEquals(
        Kind.NOT_TRUSTED, HttpFetch.kindOf(new IOException(new CertificateException("marked"))));
    assertEquals(Kind.NO_NETWORK, HttpFetch.kindOf(new SSLException("marked")));
    assertEquals(Kind.NO_NETWORK, HttpFetch.kindOf(new ConnectException("marked")));
  }

  @Test
  void theThreadsBeginWithTheFirstFetchAndEndWithTheClient() throws InterruptedException {
    serve("/marked.ics", answering(200, CALENDAR));
    Set<Thread> before = clientThreads();
    HttpFetch other = new HttpFetch("orgami/1.2.3", LIMITS);
    assertEquals(before, clientThreads());

    other.fetch(Request.first(address("/marked.ics")));
    Set<Thread> started = clientThreads();
    started.removeAll(before);
    assertNotEquals(Set.of(), started);

    other.close();
    other.close();
    for (Thread thread : started) {
      // The helpers of its pool end by themselves, later; the one that selects ends now.
      if (thread.getName().contains("Selector")) {
        assertTrue(thread.join(Duration.ofSeconds(20)));
      }
    }
    assertEquals(Failed.of(Kind.NO_NETWORK), other.fetch(Request.first(address("/marked.ics"))));
    assertEquals(1, seen.size());
  }

  private static Set<Thread> clientThreads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(thread -> thread.getName().startsWith("HttpClient-"))
        .collect(Collectors.toSet());
  }

  @Test
  void closingGivesUpWhatIsUnderWay() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch end = new CountDownLatch(1);
    serve(
        "/marked.ics",
        _ -> {
          asked.countDown();
          await(end);
        });
    AtomicReference<Answer> answer = new AtomicReference<>();
    Request request = Request.first(address("/marked.ics"));
    Thread asking = Thread.ofVirtual().start(() -> answer.set(fetch.fetch(request)));
    await(asked);

    fetch.close();

    assertTrue(asking.join(Duration.ofSeconds(20)));
    assertEquals(Failed.of(Kind.NO_NETWORK), answer.get());
    end.countDown();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "orgami", "orgami/1 (marked)", "orgami/1\r\nA: marked", "orgami/"})
  void theAgentIsANameAndAVersion(String agent) {
    IllegalArgumentException refused =
        assertThrows(IllegalArgumentException.class, () -> new HttpFetch(agent));

    assertTellsNothing(refused.getMessage());
  }

  @Test
  void aStatusGoesWithARefusalOnly() {
    assertThrows(
        IllegalArgumentException.class, () -> new Failed(Kind.TIMEOUT, OptionalInt.of(500)));
    assertThrows(
        IllegalArgumentException.class, () -> new Failed(Kind.REFUSED, OptionalInt.empty()));
  }
}
