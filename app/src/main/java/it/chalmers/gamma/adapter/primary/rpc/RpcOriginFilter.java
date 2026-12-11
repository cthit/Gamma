package it.chalmers.gamma.adapter.primary.rpc;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets through only calls that Gamma's own pages make in a browser, before anything else looks at
 * them, including the security filters.
 *
 * <p>A call must be a {@code POST} that the browser says comes from Gamma itself: {@code
 * Sec-Fetch-Site: same-origin} and an {@code Origin} of Gamma's base url. It must also have the
 * {@code Connect-Protocol-Version} header, which no other site can make a browser send without a
 * CORS preflight, and Gamma answers no preflight. Other sites, including other subdomains of the
 * same domain, can therefore neither call the API with a user's session nor read what it answers.
 *
 * <p>The session cookie is the only way to authenticate a call: the API is not part of the api key
 * or OAuth2 filter chains.
 */
public final class RpcOriginFilter extends OncePerRequestFilter {

  private final String origin;

  public RpcOriginFilter(String baseUrl) {
    this.origin = originOf(baseUrl);
  }

  /**
   * Registered for {@code /rpc/*} only, but checks the path itself as well, the way everything
   * after it matches it: decoded and normalised, so that {@code /%72pc/} is checked like {@code
   * /rpc/}.
   */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !RpcDispatcher.isCall(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Only Gamma's pages may read what a call answers, even when a browser loads it some other way.
    response.setHeader("Cross-Origin-Resource-Policy", "same-origin");

    if (!"POST".equals(request.getMethod())) {
      response.setHeader("Allow", "POST");
      RpcErrors.write(response, RpcCode.UNIMPLEMENTED, "Calls must be POST");
      response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
      return;
    }
    if (!"same-origin".equals(request.getHeader("Sec-Fetch-Site"))
        || !this.origin.equals(request.getHeader("Origin"))) {
      RpcErrors.write(response, RpcCode.PERMISSION_DENIED, "Calls must come from Gamma itself");
      return;
    }
    if (!"1".equals(request.getHeader("Connect-Protocol-Version"))) {
      RpcErrors.write(response, RpcCode.INVALID_ARGUMENT, "Connect-Protocol-Version must be 1");
      return;
    }
    // Gamma's pages never encode the path of a call. One that is encoded, such as /%72pc/, is not
    // theirs, and would only be a way around rules that compare the path as it is written.
    if (!RpcDispatcher.isPlainCallPath(request)) {
      RpcErrors.write(response, RpcCode.UNIMPLEMENTED, "No such method");
      response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      return;
    }
    chain.doFilter(request, response);
  }

  /** The origin of a url as a browser sends it: scheme, host and a port that isn't the default. */
  static String originOf(String url) {
    URI uri = URI.create(url);
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    int port = uri.getPort();
    boolean defaultPort =
        port == -1
            || (scheme.equals("https") && port == 443)
            || (scheme.equals("http") && port == 80);
    return scheme + "://" + host + (defaultPort ? "" : ":" + port);
  }
}
