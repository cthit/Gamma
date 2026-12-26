package it.chalmers.gamma.mail;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.ToIntFunction;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Carries mail from Gamma to the mail server while it is open. It sees the whole request, can do
 * something while Gamma waits for the answer, and can answer instead of the mail server.
 */
final class Postman extends ProxySelector implements AutoCloseable {

  static final int DELIVER = 0;

  /** Closes the connection without an answer. */
  static final int DROP = -1;

  record Request(
      String method, String path, Map<String, List<String>> headers, String id, JsonNode mail) {
    String to() {
      return this.mail.get("to").asString();
    }

    String header(String name) {
      return this.headers.get(name).getFirst();
    }
  }

  private static final HttpClient MAIL_SERVER =
      HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

  private final JsonMapper json = JsonMapper.builder().build();
  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final ProxySelector previous = ProxySelector.getDefault();
  private final HttpServer server;
  private volatile ToIntFunction<Request> answer = request -> DELIVER;

  Postman() {
    try {
      this.server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    this.server.createContext("/", this::carry);
    this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    this.server.start();
    ProxySelector.setDefault(this);
  }

  /** Decides the status of every answer from now on, or {@link #DELIVER} or {@link #DROP}. */
  Postman answers(ToIntFunction<Request> answer) {
    this.answer = answer;
    return this;
  }

  Postman answers(int status) {
    return answers(request -> status);
  }

  List<Request> requests() {
    return List.copyOf(this.requests);
  }

  List<String> receivers() {
    return this.requests.stream().map(Request::to).toList();
  }

  private void carry(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      String id = exchange.getRequestHeaders().getFirst("Idempotency-Key");
      var request =
          new Request(
              exchange.getRequestMethod(),
              exchange.getRequestURI().getPath(),
              Map.copyOf(exchange.getRequestHeaders()),
              id,
              this.json.readTree(body));
      this.requests.add(request);
      int status = this.answer.applyAsInt(request);
      if (status == DROP) return;
      if (status == DELIVER) {
        status =
            MAIL_SERVER
                .send(
                    HttpRequest.newBuilder(exchange.getRequestURI())
                        .header("Idempotency-Key", id)
                        .POST(BodyPublishers.ofByteArray(body))
                        .build(),
                    BodyHandlers.discarding())
                .statusCode();
      }
      if (status / 100 == 3) exchange.getResponseHeaders().set("Location", "/login");
      exchange.sendResponseHeaders(status, -1);
    } catch (InterruptedException error) {
      throw new IOException(error);
    }
  }

  @Override
  public List<Proxy> select(URI uri) {
    return List.of(
        uri.getPath().equals("/mail")
            ? new Proxy(Proxy.Type.HTTP, this.server.getAddress())
            : Proxy.NO_PROXY);
  }

  @Override
  public void connectFailed(URI uri, SocketAddress address, IOException error) {}

  @Override
  public void close() {
    ProxySelector.setDefault(this.previous);
    this.server.stop(0);
  }
}
