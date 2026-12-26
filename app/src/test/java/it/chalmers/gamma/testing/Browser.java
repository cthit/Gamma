package it.chalmers.gamma.testing;

import com.google.protobuf.Message;
import it.chalmers.gamma.platform.rpc.RpcService;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.rpc.v1.SessionServiceRpc;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class Browser {

  public static final String ORIGIN = "http://localhost:8081";

  static final String HOST = "localhost";
  private static final String SESSION_COOKIE = "gamma";
  private static final HttpClient CLIENT =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  private final String address;
  private final Map<String, String> cookies = new ConcurrentHashMap<>();
  private final Map<String, String> headers = new ConcurrentHashMap<>();
  private String csrf;
  private String csrfSession;

  public Browser(int port) {
    this.address = "http://localhost:" + port;
  }

  public String address() {
    return this.address;
  }

  public <S extends RpcService> S rpc(Class<S> service) {
    InvocationHandler call =
        (proxy, method, arguments) -> {
          if (method.getDeclaringClass() == Object.class) return method.invoke(this, arguments);
          String name = method.getName();
          var answer =
              (Message) method.getReturnType().getMethod("getDefaultInstance").invoke(null);
          return call(
              service.getField("SERVICE_NAME").get(null)
                  + "/"
                  + Character.toUpperCase(name.charAt(0))
                  + name.substring(1),
              (Message) arguments[0],
              answer);
        };
    return service.cast(
        Proxy.newProxyInstance(service.getClassLoader(), new Class<?>[] {service}, call));
  }

  @SuppressWarnings("unchecked")
  public <R extends Message> R call(String method, Message request, R answer) {
    var response = send(rpcRequest(method, request.toByteArray(), "application/proto"));
    if (response.statusCode() != 200) {
      throw new Refused(response.statusCode(), new String(response.body(), StandardCharsets.UTF_8));
    }
    try {
      return (R) answer.getParserForType().parseFrom(response.body());
    } catch (IOException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  public GetSessionResponse session() {
    return rpc(SessionServiceRpc.class).getSession(GetSessionRequest.getDefaultInstance());
  }

  public boolean isSignedIn() {
    return session().hasUser();
  }

  public Page enterPassword(String cidOrEmail, String password) {
    return post("/login", "username", cidOrEmail, "password", password);
  }

  public Page get(String path) {
    return page(request(path).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8").GET());
  }

  public Page getJson(String path) {
    return page(request(path).header("Accept", "application/json").GET());
  }

  public Page follow(Page redirect) {
    if (redirect.path() == null) throw new AssertionError("Not a redirect: " + redirect);
    return get(redirect.path());
  }

  public Page post(String path, String... fields) {
    String csrfToken = csrf();
    return page(
        request(path)
            .header("Accept", "text/html")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form(fields) + "&_csrf=" + csrfToken)));
  }

  public static String form(String... fields) {
    var form = new StringJoiner("&");
    for (int i = 0; i < fields.length; i += 2) {
      form.add(fields[i] + "=" + URLEncoder.encode(fields[i + 1], StandardCharsets.UTF_8));
    }
    return form.toString();
  }

  public Page postJson(String path, String body) {
    boolean isPage = !this.headers.containsKey("Authorization");
    String token = isPage ? csrf() : null;
    var request = request(path).header("Content-Type", "application/json");
    if (isPage) request.header("X-CSRF-TOKEN", token);
    return page(request.POST(BodyPublishers.ofString(body)));
  }

  public Page send(HttpRequest request) {
    return page(request);
  }

  public HttpRequest.Builder request(String path) {
    var request = HttpRequest.newBuilder(URI.create(this.address + path));
    if (!this.cookies.isEmpty()) {
      request.header(
          "Cookie",
          this.cookies.entrySet().stream()
              .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
              .collect(Collectors.joining("; ")));
    }
    this.headers.forEach(request::header);
    return request;
  }

  public HttpRequest.Builder rpcRequest(String method, byte[] body, String contentType) {
    String token = method.endsWith("SessionService/GetSession") ? null : csrf();
    var request =
        request("/rpc/" + method)
            .header("Content-Type", contentType)
            .header("Connect-Protocol-Version", "1")
            .header("Origin", ORIGIN)
            .header("Sec-Fetch-Site", "same-origin")
            .POST(BodyPublishers.ofByteArray(body));
    if (token != null) request.header("X-CSRF-TOKEN", token);
    return request;
  }

  public Browser with(String header, String value) {
    this.headers.put(header, value);
    return this;
  }

  public Browser on(String page) {
    return with("X-Gamma-Page", page);
  }

  public Browser at(String ipAddress) {
    return with("X-Forwarded-For", ipAddress);
  }

  public String cookie(String name) {
    return this.cookies.get(name);
  }

  public Browser setCookie(String name, String value) {
    this.cookies.put(name, value);
    return this;
  }

  public String sessionId() {
    String cookie = cookie(SESSION_COOKIE);
    return cookie == null
        ? null
        : new String(Base64.getDecoder().decode(cookie), StandardCharsets.UTF_8);
  }

  Browser useSession(String id) {
    return setCookie(
        SESSION_COOKIE, Base64.getEncoder().encodeToString(id.getBytes(StandardCharsets.UTF_8)));
  }

  public synchronized String csrf() {
    if (this.csrf == null || !String.valueOf(cookie(SESSION_COOKIE)).equals(this.csrfSession)) {
      this.csrf = session().getCsrfToken();
      this.csrfSession = String.valueOf(cookie(SESSION_COOKIE));
    }
    return this.csrf;
  }

  private Page page(HttpRequest.Builder request) {
    return page(request.build());
  }

  private Page page(HttpRequest request) {
    var response = exchange(request);
    return new Page(response.statusCode(), response.headers(), response.body());
  }

  private HttpResponse<byte[]> send(HttpRequest.Builder request) {
    return exchange(request.build());
  }

  private HttpResponse<byte[]> exchange(HttpRequest request) {
    try {
      var response = CLIENT.send(request, BodyHandlers.ofByteArray());
      for (String header : response.headers().allValues("Set-Cookie")) {
        for (HttpCookie cookie : HttpCookie.parse(header)) {
          if (cookie.getMaxAge() == 0 || cookie.getValue().isEmpty()) {
            this.cookies.remove(cookie.getName());
          } else {
            this.cookies.put(cookie.getName(), cookie.getValue());
          }
        }
      }
      return response;
    } catch (IOException error) {
      throw new AssertionError(error);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new AssertionError(error);
    }
  }
}
