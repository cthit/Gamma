package it.chalmers.gamma.adapter.primary.rpc;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

public final class RpcOriginFilter extends OncePerRequestFilter {

  private final String origin;

  public RpcOriginFilter(String baseUrl) {
    this.origin = originOf(baseUrl);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !RpcDispatcher.isCall(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    response.setHeader("Cross-Origin-Resource-Policy", "same-origin");

    if (!"POST".equals(request.getMethod())) {
      response.setHeader("Allow", "POST");
      RpcErrors.write(
          response,
          new RpcException(
              HttpStatus.METHOD_NOT_ALLOWED, RpcCode.UNIMPLEMENTED, "Calls must be POST"));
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
    if (!RpcDispatcher.isPlainCallPath(request)) {
      RpcErrors.write(response, RpcException.noSuchMethod());
      return;
    }
    chain.doFilter(request, response);
  }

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
