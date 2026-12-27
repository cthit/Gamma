package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.LocalPath;
import it.chalmers.gamma.platform.rpc.RpcPath;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

class ReturnTo extends OncePerRequestFilter {

  private static final String PARAMETER = "return-to";
  private static final String ATTRIBUTE =
      "it.chalmers.gamma.security.signin.PageRedirects.CONTINUATIONS";
  private static final Set<String> STEPS =
      Set.of(SignInPages.LOGIN, SignInPages.CONFIRM, SignInPages.TOTP, SignInPages.EMAIL);
  private static final int KEPT = 5;
  private static final Duration VALIDITY = Duration.ofMinutes(5);
  private static final SecureRandom RANDOM = new SecureRandom();

  private record Continuation(String page, Instant expiresAt) implements Serializable {}

  private final SavedPages savedPages;

  ReturnTo(SavedPages savedPages) {
    this.savedPages = savedPages;
  }

  static String after(String step, HttpServletRequest call) {
    String page =
        RpcPath.isCall(call)
            ? page(call.getHeader(SavedPages.PAGE_HEADER)).map(URI::toString).orElse("")
            : "";
    byte[] random = new byte[18];
    RANDOM.nextBytes(random);
    String id = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    var session = call.getSession();
    synchronized (WebUtils.getSessionMutex(session)) {
      var continuations = continuations(session);
      continuations.put(id, new Continuation(page, Instant.now().plus(VALIDITY)));
      while (continuations.size() > KEPT) continuations.pollFirstEntry();
      session.setAttribute(ATTRIBUTE, continuations);
    }
    return UriComponentsBuilder.fromUriString(step).queryParam(PARAMETER, id).build().toUriString();
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !"GET".equals(request.getMethod())
        || request.getPathInfo() != null
        || !STEPS.contains(request.getServletPath())
        || request.getParameter(PARAMETER) == null;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    take(request.getParameter(PARAMETER), request.getSession(false))
        .ifPresentOrElse(
            page -> this.savedPages.save(page, request, response),
            () -> this.savedPages.removeRequest(request, response));
    response.sendRedirect(request.getServletPath() + queryWithoutParameter(request));
  }

  private static Optional<URI> take(String id, @Nullable HttpSession session) {
    if (session == null) return Optional.empty();
    synchronized (WebUtils.getSessionMutex(session)) {
      var continuations = continuations(session);
      var continuation = continuations.remove(id);
      session.setAttribute(ATTRIBUTE, continuations);
      return continuation == null ? Optional.empty() : page(continuation.page());
    }
  }

  @SuppressWarnings("unchecked")
  private static LinkedHashMap<String, Continuation> continuations(HttpSession session) {
    var continuations = new LinkedHashMap<String, Continuation>();
    if (session.getAttribute(ATTRIBUTE) instanceof Map<?, ?> saved) {
      continuations.putAll((Map<String, Continuation>) saved);
    }
    var now = Instant.now();
    continuations.values().removeIf(continuation -> !continuation.expiresAt().isAfter(now));
    return continuations;
  }

  private static Optional<URI> page(@Nullable String text) {
    if (!LocalPath.is(text)) return Optional.empty();
    try {
      var page = new URI(text);
      String path = page.getPath();
      boolean isCall =
          path == null
              || StringUtils.cleanPath(path.replaceAll("/{2,}", "/")).startsWith(RpcPath.PREFIX);
      return isCall ? Optional.empty() : Optional.of(page);
    } catch (URISyntaxException notAPage) {
      return Optional.empty();
    }
  }

  private static String queryWithoutParameter(HttpServletRequest request) {
    if (request.getQueryString() == null) return "";
    String rest =
        Arrays.stream(request.getQueryString().split("&"))
            .filter(parameter -> !PARAMETER.equals(nameOf(parameter)))
            .collect(Collectors.joining("&"));
    return rest.isEmpty() ? "" : "?" + rest;
  }

  private static String nameOf(String parameter) {
    String name = parameter.split("=", 2)[0];
    try {
      return URLDecoder.decode(name, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException notEncoded) {
      return name;
    }
  }
}
