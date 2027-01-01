package orgami.engine.calendars;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import orgami.engine.calendars.Address.Reading;
import orgami.engine.calendars.Address.Refusal;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Fetch.Answer.NotChanged;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Fetches calendars over the network, with the client of the JDK.
 *
 * <p>What is sent is one {@code GET}, with the name and version of orgami, that a compressed answer
 * is welcome, and what the last answer said of itself. No cookie is kept, nobody is authenticated,
 * and no header says anything of the user or of the machine. At most five redirects are followed,
 * never from {@code https} to {@code http}. An answer takes 20 seconds to connect and 60 in all at
 * most, and 20 MB: the rest of a longer one is not read.
 *
 * <p>Certificates are judged by the JDK's own list. The proxies are those of {@link
 * ProxySelector#getDefault()}, which are those of the system only if the JVM was started with
 * {@code java.net.useSystemProxies}.
 *
 * <p>For any number of threads, each of which waits for its own answer. The client and its threads
 * are made at the first fetch and last until {@link #close()}.
 */
public final class HttpFetch implements Fetch, AutoCloseable {
  /**
   * How much is waited for and read.
   *
   * @param connect to connect to one server
   * @param whole for the answer, redirects and body included
   * @param bytes of the body, as it comes and decompressed
   */
  record Limits(Duration connect, Duration whole, int bytes) {
    static final Limits USUAL =
        new Limits(Duration.ofSeconds(20), Duration.ofSeconds(60), 20_000_000);
  }

  private static final Log LOG = Log.of(HttpFetch.class);

  private static final int MAX_REDIRECTS = 5;
  private static final Pattern AGENT = Pattern.compile("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+");

  /** What the client accepts as a header, of a length that nobody needs more of. */
  private static final Pattern VALIDATOR = Pattern.compile("[\\x21-\\x7e][\\x20-\\x7e]{0,999}");

  private static final String BEGINNING = "BEGIN:VCALENDAR";

  private final String agent;
  private final Limits limits;

  // Guarded by this.
  private Optional<HttpClient> client = Optional.empty();
  private boolean closed;

  /**
   * @param agent how orgami presents itself, {@code orgami/<version>}: a name and a version,
   *     without blanks, and nothing about the machine
   * @throws IllegalArgumentException if it has another form
   */
  public HttpFetch(String agent) {
    this(agent, Limits.USUAL);
  }

  HttpFetch(String agent, Limits limits) {
    if (!AGENT.matcher(agent).matches()) {
      throw new IllegalArgumentException("the agent is not a name and a version");
    }
    this.agent = agent;
    this.limits = limits;
  }

  /**
   * {@inheritDoc}
   *
   * <p>An interrupted thread gets {@link Kind#TIMEOUT} and stays interrupted. After {@link
   * #close()} the answer is {@link Kind#NO_NETWORK}.
   */
  @Override
  public Answer fetch(Request request) {
    LogValue name = request.address().forLog();
    Answer answer = ask(request);
    switch (answer) {
      case Fresh fresh ->
          LOG.debug(
              "calendar {0}: fetched, {1} bytes", name, LogValue.number(fresh.bytes().length));
      case NotChanged _ -> LOG.debug("calendar {0}: not changed", name);
      case Failed failed when failed.status().isPresent() ->
          LOG.info(
              "calendar {0}: not fetched, status {1}",
              name, LogValue.number(failed.status().getAsInt()));
      case Failed failed ->
          LOG.info("calendar {0}: not fetched, {1}", name, LogValue.code(failed.kind()));
    }
    return answer;
  }

  private Answer ask(Request request) {
    try {
      return follow(request);
    } catch (TimeoutException e) {
      return Failed.of(Kind.TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Failed.of(Kind.TIMEOUT);
    } catch (ExecutionException e) {
      // The message may name the host: only the classes are told.
      LOG.debug("calendar {0}: {1}", request.address().forLog(), LogValue.type(e.getCause()));
      return Failed.of(kindOf(e.getCause()));
    } catch (RuntimeException e) {
      // The client could not be made, or does not take a request that an address allows.
      LOG.warning("calendar {0}: {1}", request.address().forLog(), LogValue.type(e));
      return Failed.of(Kind.NO_NETWORK);
    }
  }

  private Answer follow(Request request)
      throws ExecutionException, InterruptedException, TimeoutException {
    long end = System.nanoTime() + limits.whole().toNanos();
    Address at = request.address();
    for (int followed = 0; ; followed++) {
      Optional<HttpClient> open = client();
      if (open.isEmpty()) {
        return Failed.of(Kind.NO_NETWORK);
      }
      HttpResponse<Optional<byte[]>> response = send(open.get(), at, request, end);
      Optional<String> location = response.headers().firstValue("Location");
      if (!isRedirect(response.statusCode()) || location.isEmpty()) {
        return answer(request, response);
      }
      if (followed == MAX_REDIRECTS) {
        return Failed.of(Kind.TOO_MANY_REDIRECTS);
      }
      switch (at.redirected(location.get())) {
        case Reading.Accepted(Address next) -> at = next;
        case Reading.Refused(Refusal reason) -> {
          return notFollowed(reason, response.statusCode());
        }
      }
    }
  }

  /**
   * The client follows no redirect itself: it would stop after four without saying why, and give
   * the answer that it did not follow. Nor does its own limit of time cover the body.
   */
  private HttpResponse<Optional<byte[]>> send(
      HttpClient open, Address at, Request request, long end)
      throws ExecutionException, InterruptedException, TimeoutException {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(at.uri())
            .GET()
            .header("User-Agent", agent)
            .header("Accept-Encoding", "gzip");
    usable(request.entityTag()).ifPresent(tag -> builder.header("If-None-Match", tag));
    usable(request.lastModified()).ifPresent(date -> builder.header("If-Modified-Since", date));
    CompletableFuture<HttpResponse<Optional<byte[]>>> response =
        open.sendAsync(
            builder.build(),
            // Of an answer that brings no calendar, the body is not read.
            info -> new CappedBody(bringsFile(info.statusCode()) ? limits.bytes() : 0));
    try {
      return response.get(end - System.nanoTime(), TimeUnit.NANOSECONDS);
    } finally {
      // Gives up the exchange if there is no answer yet; else without effect.
      response.cancel(true);
    }
  }

  private static boolean isRedirect(int status) {
    return switch (status) {
      case 301, 302, 303, 307, 308 -> true;
      default -> false;
    };
  }

  /** 203 is a 200 that a proxy has touched. */
  private static boolean bringsFile(int status) {
    return status == 200 || status == 203;
  }

  private Answer answer(Request request, HttpResponse<Optional<byte[]>> response) {
    int status = response.statusCode();
    if (bringsFile(status)) {
      return file(response.headers(), response.body());
    }
    if (status == 304 && isConditional(request)) {
      return new NotChanged();
    }
    if (status == 404 || status == 410) {
      return Failed.of(Kind.NOT_FOUND);
    }
    return status / 100 == 2 ? Failed.of(Kind.NOT_A_CALENDAR) : Failed.refused(status);
  }

  /** Whether the request was sent with a condition. */
  private static boolean isConditional(Request request) {
    return usable(request.entityTag()).isPresent() || usable(request.lastModified()).isPresent();
  }

  private Answer file(HttpHeaders headers, Optional<byte[]> body) {
    Optional<byte[]> bytes = body;
    if (body.isPresent() && isCompressed(headers)) {
      try {
        bytes = decompressed(body.get());
      } catch (IOException e) {
        return Failed.of(Kind.NOT_A_CALENDAR);
      }
    }
    if (bytes.isEmpty()) {
      return Failed.of(Kind.TOO_LARGE);
    }
    return beginsAsCalendar(bytes.get())
        ? new Fresh(
            bytes.get(),
            usable(headers.firstValue("ETag")),
            usable(headers.firstValue("Last-Modified")))
        : Failed.of(Kind.NOT_A_CALENDAR);
  }

  private static boolean isCompressed(HttpHeaders headers) {
    String encoding = headers.firstValue("Content-Encoding").orElse("").strip();
    return encoding.equalsIgnoreCase("gzip") || encoding.equalsIgnoreCase("x-gzip");
  }

  /** Empty if it is larger than the limit, past which nothing is decompressed. */
  private Optional<byte[]> decompressed(byte[] compressed) throws IOException {
    try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
      byte[] bytes = input.readNBytes(limits.bytes());
      return input.read() < 0 ? Optional.of(bytes) : Optional.empty();
    }
  }

  /** Whether a calendar begins after a byte order mark and blank lines, if there are any. */
  static boolean beginsAsCalendar(byte[] bytes) {
    int start = 0;
    if (bytes.length >= 3
        && bytes[0] == (byte) 0xEF
        && bytes[1] == (byte) 0xBB
        && bytes[2] == (byte) 0xBF) {
      start = 3;
    }
    while (start < bytes.length && " \t\r\n".indexOf(bytes[start]) >= 0) {
      start++;
    }
    int length = Math.min(BEGINNING.length(), bytes.length - start);
    return new String(bytes, start, length, StandardCharsets.ISO_8859_1)
        .equalsIgnoreCase(BEGINNING);
  }

  /** A text that the client would refuse as a header is not worth an exception. */
  private static Optional<String> usable(Optional<String> validator) {
    return validator.filter(text -> VALIDATOR.matcher(text).matches());
  }

  /** The failure for a redirect to an address that is refused. */
  static Failed notFollowed(Refusal reason, int status) {
    return reason == Refusal.HTTP_NOT_ALLOWED ? Failed.of(Kind.LEFT_HTTPS) : Failed.refused(status);
  }

  /** The kind of a failure of the client, told by its class and by those of its causes. */
  static Kind kindOf(Throwable failure) {
    for (Throwable at = failure; at != null; at = at.getCause()) {
      if (at instanceof HttpTimeoutException) {
        return Kind.TIMEOUT;
      }
      if (at instanceof SSLHandshakeException
          || at instanceof SSLPeerUnverifiedException
          || at instanceof CertificateException) {
        return Kind.NOT_TRUSTED;
      }
    }
    return Kind.NO_NETWORK;
  }

  /** The client, made now if it is the first time; none once this is closed. */
  private synchronized Optional<HttpClient> client() {
    if (client.isEmpty() && !closed) {
      HttpClient.Builder builder =
          HttpClient.newBuilder()
              // One file now and then. Over http, the other version would add headers of its own.
              .version(HttpClient.Version.HTTP_1_1)
              .followRedirects(HttpClient.Redirect.NEVER)
              .connectTimeout(limits.connect());
      ProxySelector proxies = ProxySelector.getDefault();
      if (proxies != null) {
        builder.proxy(proxies);
      }
      client = Optional.of(builder.build());
    }
    return client;
  }

  /** Ends the client and gives up what is under way, without waiting. May be called twice. */
  @Override
  public synchronized void close() {
    closed = true;
    client.ifPresent(HttpClient::shutdownNow);
    client = Optional.empty();
  }
}
