package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.adapter.primary.rpc.PageRedirectsSupport;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.adapter.primary.rpc.RpcErrors;
import it.chalmers.gamma.rpc.v1.Redirect;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Serializable;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

/**
 * Sends the browser to a sign-in step, and remembers the page to return to afterwards.
 *
 * <p>Page loads get a plain redirect, and the page is saved as the session's request to return to
 * as the browser is sent to the step. Calls of the web interface ({@code /rpc/}) can't be
 * redirected, so they get a Connect error with a {@link Redirect} detail, and the web interface
 * loads that page, unless the user has gone elsewhere meanwhile. So the page the call was made
 * from, which the web interface sends in the {@value #PAGE_HEADER} header, is not saved as the call
 * is answered: the step's location carries a continuation (the {@value #CONTINUATION} parameter), a
 * random id that the session maps to the page, and only loading that location saves it (see {@link
 * #followContinuation}). A redirect that the browser doesn't follow changes nothing.
 */
public final class PageRedirects {

  public static final String PAGE_HEADER = "X-Gamma-Page";

  /** The parameter of a sign-in step's location that says where it returns to. */
  public static final String CONTINUATION = "return-to";

  /** The sign-in steps that a call is sent to, which follow a continuation as they are loaded. */
  public static final Set<String> STEPS =
      Set.of(
          "/login",
          "/login/confirm",
          TotpAuthenticationFilter.URL,
          EmailCodeAuthenticationFilter.URL);

  /** How many continuations a session keeps: those of its latest calls that needed a step. */
  static final int CONTINUATIONS_KEPT = 5;

  /** How long a continuation can be followed: the web interface follows it right away. */
  static final Duration CONTINUATION_VALIDITY = Duration.ofMinutes(5);

  private static final String CONTINUATIONS = PageRedirects.class.getName() + ".CONTINUATIONS";

  private static final SecureRandom RANDOM = new SecureRandom();

  private PageRedirects() {}

  public static boolean isRpc(HttpServletRequest request) {
    return RpcDispatcher.isCall(request);
  }

  public static void redirect(HttpServletRequest request, HttpServletResponse response, String url)
      throws IOException {
    if (isRpc(request)) {
      RpcErrors.write(
          response,
          RpcCode.UNAUTHENTICATED,
          "Continue on another page",
          Redirect.newBuilder().setLocation(url).build());
    } else {
      response.sendRedirect(url);
    }
  }

  /**
   * Tells the web interface to load {@code page} again, for a new CSRF token, when the session
   * behind its token has ended or changed.
   */
  public static void reloadForNewToken(HttpServletResponse response, String page)
      throws IOException {
    RpcErrors.write(
        response,
        RpcCode.UNAUTHENTICATED,
        "Load the page again",
        Redirect.newBuilder().setLocation(page).setReload(true).build());
  }

  /**
   * Browsers fetch icons on their own, and those requests are denied like any page while signing
   * in. Saving one would send the user to the icon once signed in, so only documents are saved.
   */
  private static boolean isPageLoad(HttpServletRequest request) {
    if (!"GET".equals(request.getMethod()) || isRpc(request)) {
      return false;
    }
    String path = request.getRequestURI();
    String file = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
    if (file.startsWith("favicon.") || file.startsWith("apple-touch-icon")) {
      return false;
    }
    String destination = request.getHeader("Sec-Fetch-Dest");
    return destination == null || "document".equals(destination);
  }

  public static HttpSessionRequestCache requestCache() {
    RequestMatcher pageLoads = PageRedirects::isPageLoad;
    HttpSessionRequestCache requestCache =
        new HttpSessionRequestCache() {
          @Override
          public void saveRequest(HttpServletRequest request, HttpServletResponse response) {
            if (request instanceof PageLoad || pageLoads.matches(request)) {
              super.saveRequest(new WithoutFetchMetadata(request), response);
            }
          }
        };
    requestCache.setMatchingRequestParameterName(null);
    return requestCache;
  }

  /**
   * The page that a call of the web interface was made from, as the browser loads it: a page of
   * Gamma itself, never another site nor a call. Empty when the call names none that is.
   */
  static Optional<URI> pageOfRpc(HttpServletRequest request) {
    if (!isRpc(request)) {
      return Optional.empty();
    }
    return page(request.getHeader(PAGE_HEADER));
  }

  /** {@code page} as the browser loads it, if it is a page of Gamma itself and not a call. */
  private static Optional<URI> page(String page) {
    if (!PageRedirectsSupport.isSamePath(page)) {
      return Optional.empty();
    }
    URI uri;
    try {
      uri = new URI(page);
    } catch (URISyntaxException e) {
      return Optional.empty();
    }
    // Decoded and normalised, the way the page would be matched when it is loaded again, so that
    // neither /%72pc/ nor /me/%2e%2e/rpc/ is saved as a page.
    String path = uri.getPath();
    if (path == null
        || StringUtils.cleanPath(path.replaceAll("/{2,}", "/")).startsWith(RpcDispatcher.PATH)) {
      return Optional.empty();
    }
    return Optional.of(uri);
  }

  /** A page to return to after a sign-in step, or home if it is empty, until {@code expiresAt}. */
  private record Continuation(String page, Instant expiresAt) implements Serializable {}

  /**
   * The location of the sign-in step {@code step} for a call of the web interface: it carries a
   * continuation to the page the call was made from, or home when the call names no page of Gamma,
   * that loading it follows (see {@link #followContinuation}). Nothing else is saved: a redirect
   * that the browser doesn't follow changes nothing.
   */
  public static String stepForRpc(HttpServletRequest request, String step) {
    // None returns home, like a continuation that the session doesn't know.
    String page = pageOfRpc(request).map(URI::toString).orElse("");
    byte[] bytes = new byte[18];
    RANDOM.nextBytes(bytes);
    String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    HttpSession session = request.getSession();
    synchronized (WebUtils.getSessionMutex(session)) {
      Map<String, Continuation> continuations = continuations(session);
      continuations.put(id, new Continuation(page, Instant.now().plus(CONTINUATION_VALIDITY)));
      while (continuations.size() > CONTINUATIONS_KEPT) {
        continuations.remove(continuations.keySet().iterator().next());
      }
      session.setAttribute(CONTINUATIONS, continuations);
    }
    return UriComponentsBuilder.fromUriString(step)
        .queryParam(CONTINUATION, id)
        .build()
        .toUriString();
  }

  /** The continuations of a session that can still be followed, oldest first: a copy. */
  @SuppressWarnings("unchecked")
  private static LinkedHashMap<String, Continuation> continuations(HttpSession session) {
    LinkedHashMap<String, Continuation> continuations = new LinkedHashMap<>();
    if (session.getAttribute(CONTINUATIONS) instanceof Map<?, ?> saved) {
      continuations.putAll((Map<String, Continuation>) saved);
    }
    Instant now = Instant.now();
    continuations.values().removeIf(continuation -> !continuation.expiresAt().isAfter(now));
    return continuations;
  }

  /**
   * Follows the continuation of a sign-in step's location as the browser loads it (see {@link
   * #stepForRpc}): its page becomes the session's request to return to after the step, once. A
   * continuation that the session doesn't know, such as a forged one, an old one or one of another
   * session, returns home instead. The browser is then sent to the step's location without it, so
   * that loading the step again, or going back to it, doesn't follow it again.
   *
   * @return whether the request was a step's location with a continuation, which is answered
   */
  public static boolean followContinuation(
      HttpServletRequest request, HttpServletResponse response, RequestCache requestCache)
      throws IOException {
    String step = request.getServletPath();
    if (!"GET".equals(request.getMethod())
        || isRpc(request)
        || request.getPathInfo() != null
        || !STEPS.contains(step)) {
      return false;
    }
    String id = request.getParameter(CONTINUATION);
    if (id == null) {
      return false;
    }
    Optional<URI> page = Optional.empty();
    HttpSession session = request.getSession(false);
    if (session != null) {
      synchronized (WebUtils.getSessionMutex(session)) {
        Map<String, Continuation> continuations = continuations(session);
        Continuation continuation = continuations.remove(id);
        session.setAttribute(CONTINUATIONS, continuations);
        if (continuation != null) {
          page = page(continuation.page());
        }
      }
    }
    if (page.isPresent()) {
      requestCache.saveRequest(new PageLoad(request, page.get()), response);
    } else {
      requestCache.removeRequest(request, response);
    }
    // The step's own parameters, such as ?error, stay as they were written.
    String query =
        Optional.ofNullable(request.getQueryString()).stream()
            .flatMap(string -> Arrays.stream(string.split("&")))
            .filter(parameter -> !CONTINUATION.equals(parameterName(parameter)))
            .collect(Collectors.joining("&"));
    response.sendRedirect(step + (query.isEmpty() ? "" : "?" + query));
    return true;
  }

  /** The name of a parameter of a query, decoded as the request's parameters are. */
  private static String parameterName(String parameter) {
    int equals = parameter.indexOf('=');
    String name = equals < 0 ? parameter : parameter.substring(0, equals);
    try {
      return URLDecoder.decode(name, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return name;
    }
  }

  /**
   * A request without its fetch metadata. Replayed with a saved request, {@code Sec-Fetch-Dest:
   * empty} of a call would stop it from being saved again at the next sign-in step.
   */
  private static class WithoutFetchMetadata extends HttpServletRequestWrapper {

    private WithoutFetchMetadata(HttpServletRequest request) {
      super(request);
    }

    private static boolean isHidden(String name) {
      return name.regionMatches(true, 0, "Sec-Fetch-", 0, 10)
          || name.equalsIgnoreCase(PAGE_HEADER)
          || name.equalsIgnoreCase("Connect-Protocol-Version")
          || name.equalsIgnoreCase("Content-Type");
    }

    @Override
    public String getHeader(String name) {
      return isHidden(name) ? null : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
      return isHidden(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
      return Collections.enumeration(
          Collections.list(super.getHeaderNames()).stream()
              .filter(name -> !isHidden(name))
              .toList());
    }
  }

  /** A page load of {@code uri}, made from a call that came from that page. */
  private static final class PageLoad extends WithoutFetchMetadata {

    private final URI uri;

    private PageLoad(HttpServletRequest request, URI uri) {
      super(request);
      this.uri = uri;
    }

    @Override
    public String getMethod() {
      return "GET";
    }

    @Override
    public String getRequestURI() {
      return this.uri.getRawPath();
    }

    @Override
    public String getServletPath() {
      return this.uri.getPath();
    }

    @Override
    public String getPathInfo() {
      return null;
    }

    @Override
    public String getQueryString() {
      return this.uri.getRawQuery();
    }

    @Override
    public StringBuffer getRequestURL() {
      StringBuffer url = new StringBuffer();
      url.append(getScheme()).append("://").append(getServerName());
      int port = getServerPort();
      if (!(("http".equals(getScheme()) && port == 80)
          || ("https".equals(getScheme()) && port == 443))) {
        url.append(':').append(port);
      }
      url.append(getRequestURI());
      return url;
    }

    @Override
    public Map<String, String[]> getParameterMap() {
      return Map.of();
    }

    @Override
    public String getParameter(String name) {
      return null;
    }

    @Override
    public Enumeration<String> getParameterNames() {
      return Collections.emptyEnumeration();
    }

    @Override
    public String[] getParameterValues(String name) {
      return null;
    }
  }
}
