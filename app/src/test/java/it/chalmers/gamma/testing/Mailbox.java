package it.chalmers.gamma.testing;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for Gotify, the mail server, and remembers what it was asked to send. */
public final class Mailbox {

  public record Mail(String to, String from, String subject, String body, String deliveryId) {

    /** The first link in the mail, as a path on Gamma. */
    public String link() {
      return find("https?://[^/\\s]+(/\\S*)");
    }

    /** The first number of six digits or more in the mail. */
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

  private record Request(String to, String from, String subject, String body) {}

  private final HttpServer server;
  private final List<Mail> sent = new CopyOnWriteArrayList<>();
  private volatile boolean broken;

  Mailbox() {
    var json = JsonMapper.builder().build();
    try {
      this.server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    this.server.createContext(
        "/mail",
        exchange -> {
          var mail = json.readValue(exchange.getRequestBody(), Request.class);
          if (!this.broken) {
            String id = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            this.sent.add(new Mail(mail.to(), mail.from(), mail.subject(), mail.body(), id));
          }
          exchange.sendResponseHeaders(this.broken ? 503 : 200, -1);
          exchange.close();
        });
    this.server.start();
  }

  String url() {
    return "http://localhost:" + this.server.getAddress().getPort();
  }

  void clear() {
    this.sent.clear();
    this.broken = false;
  }

  /** From now on, and until the next test, the mail server answers that it is broken. */
  public void breakDown() {
    this.broken = true;
  }

  public void repair() {
    this.broken = false;
  }

  List<Mail> sent() {
    return List.copyOf(this.sent);
  }
}
