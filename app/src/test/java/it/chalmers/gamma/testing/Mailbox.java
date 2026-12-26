package it.chalmers.gamma.testing;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class Mailbox implements AutoCloseable {

  public static final int DROP = -1;

  public record Mail(String to, String from, String subject, String body, String deliveryId) {

    public String link() {
      return find("https?://[^/\\s]+(/\\S*)");
    }

    public String token() {
      return find("[?&]token=([\\w-]+)");
    }

    public String code() {
      return find("\\b(\\d{6,})\\b");
    }

    public String find(String regex) {
      var matcher = Pattern.compile(regex).matcher(this.body);
      if (!matcher.find())
        throw new AssertionError("Nothing matches " + regex + " in " + this.body);
      return matcher.group(1);
    }
  }

  public record Request(
      String method, String path, Map<String, List<String>> headers, JsonNode json) {

    public String header(String name) {
      return this.headers.get(name).getFirst();
    }

    public String deliveryId() {
      return header("Idempotency-key");
    }

    public String to() {
      return text("to");
    }

    public String text(String field) {
      return this.json.get(field).asString();
    }
  }

  private final JsonMapper json = JsonMapper.builder().build();
  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private final List<Mail> sent = new CopyOnWriteArrayList<>();
  private final HttpServer server;
  private volatile ToIntFunction<Request> answer;

  public Mailbox() {
    try {
      this.server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    this.server.createContext("/", this::receive);
    this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    this.server.start();
    repair();
  }

  private void receive(HttpExchange exchange) throws IOException {
    try (exchange) {
      var request =
          new Request(
              exchange.getRequestMethod(),
              exchange.getRequestURI().getPath(),
              Map.copyOf(exchange.getRequestHeaders()),
              this.json.readTree(exchange.getRequestBody()));
      this.requests.add(request);
      int status = this.answer.applyAsInt(request);
      if (status == DROP) return;
      if (status / 100 == 2) {
        this.sent.add(
            new Mail(
                request.to(),
                request.text("from"),
                request.text("subject"),
                request.text("body"),
                request.deliveryId()));
      }
      if (status / 100 == 3) exchange.getResponseHeaders().set("Location", "/elsewhere");
      exchange.sendResponseHeaders(status, -1);
    }
  }

  public String url() {
    return "http://localhost:" + this.server.getAddress().getPort();
  }

  void clear() {
    this.requests.clear();
    this.sent.clear();
    repair();
  }

  public void breakDown() {
    answers(503);
  }

  public void repair() {
    answers(200);
  }

  public void answers(int status) {
    answers(request -> status);
  }

  public void answers(ToIntFunction<Request> answer) {
    this.answer = answer;
  }

  public List<Request> requests() {
    return List.copyOf(this.requests);
  }

  public List<String> receivers() {
    return this.requests.stream().map(Request::to).toList();
  }

  List<Mail> sent() {
    return List.copyOf(this.sent);
  }

  @Override
  public void close() {
    this.server.stop(0);
  }
}
