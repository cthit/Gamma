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

/**
 * One browser with its own cookies. It talks to Gamma over HTTP and sends what the web client
 * sends, so every filter, access rule, transaction and query is the real one. Several calls may use
 * it at the same time, like the tabs of a real browser.
 */
public final class Browser {

  /** The address Gamma believes it has, see {@code application.base-url}. */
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

  /** Where Gamma listens, which is not where it believes to be, see {@link #ORIGIN}. */
  public String address() {
    return this.address;
  }

  /**
   * A client for one RPC service. Its methods return Gamma's answer, or throw {@link Refused}:
   *
   * <pre>{@code
   * var posts = signIn(given.admin("alice")).rpc(PostServiceRpc.class);
   * posts.deletePost(DeletePostRequest.newBuilder().setId(id).build());
   * }</pre>
   */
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

  /** Calls an RPC by its full name, such as {@code gamma.web.v1.PostService/ListPosts}. */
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

  /** What the web client is told about who is signed in. */
  public GetSessionResponse session() {
    return rpc(SessionServiceRpc.class).getSession(GetSessionRequest.getDefaultInstance());
  }

  public boolean isSignedIn() {
    return session().hasUser();
  }

  /** Sends the form of the sign-in page. Most accounts must show a code after that. */
  public Page enterPassword(String cidOrEmail, String password) {
    return post("/login", "username", cidOrEmail, "password", password);
  }

  public Page get(String path) {
    return page(request(path).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8").GET());
  }

  public Page getJson(String path) {
    return page(request(path).header("Accept", "application/json").GET());
  }

  /** Opens the page that an answer redirects to. */
  public Page follow(Page redirect) {
    if (redirect.path() == null) throw new AssertionError("Not a redirect: " + redirect);
    return get(redirect.path());
  }

  /** Sends a form of a page: name, value, name, value and so on. A name may come twice. */
  public Page post(String path, String... fields) {
    // A new browser gets its session with the token, so this comes before the cookies are written.
    String token = csrf();
    return page(
        request(path)
            .header("Accept", "text/html")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form(fields) + "&_csrf=" + token)));
  }

  /** Fields the way a form sends them. */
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

  /** Sends a request the way it is, for tests of what the real web client never sends. */
  public Page send(HttpRequest request) {
    return page(request);
  }

  /** The start of a request to Gamma with this browser's cookies. */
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

  /** The request that the web client would send for an RPC. */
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

  /** From now on this browser sends the header with every request. */
  public Browser with(String header, String value) {
    this.headers.put(header, value);
    return this;
  }

  /** Tells Gamma which page the calls come from, as the web client does. */
  public Browser on(String page) {
    return with("X-Gamma-Page", page);
  }

  /** From now on the requests come from this address, as the proxy before Gamma says. */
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

  /** The id of the session in Redis, or null when the browser has no session. */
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

  /** Asks for a new token only when the session changed, like a page that is loaded once. */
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
