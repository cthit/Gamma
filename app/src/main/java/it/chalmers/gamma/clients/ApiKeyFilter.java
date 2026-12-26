package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.clients.ApiKeys.Credentials;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Finds out which service calls the public API, from the header {@code Authorization: pre-shared
 * <id of the key>:<token>}. A wrong key is answered with 401 and nothing more.
 *
 * <p>A key counts for one request. It is never kept in a session.
 */
public class ApiKeyFilter extends OncePerRequestFilter {

  private static final String SCHEME = "pre-shared ";

  private final ApiKeys keys;

  public ApiKeyFilter(ApiKeys keys) {
    this.keys = keys;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith(SCHEME)) {
      var service = credentials(header.substring(SCHEME.length())).flatMap(this.keys::check);
      if (service.isEmpty()) {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        return;
      }
      callAs(service.get(), request, response);
    }
    // Without a key the request goes on as nobody, and is refused where the rules are.
    chain.doFilter(request, response);
  }

  private static Optional<Credentials> credentials(String text) {
    var parts = text.split(":");
    if (parts.length < 2) return Optional.empty();
    try {
      return Optional.of(new Credentials(new ApiKeyId(UUID.fromString(parts[0])), parts[1]));
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }

  private static void callAs(
      Caller.Service service, HttpServletRequest request, HttpServletResponse response) {
    var context = SecurityContextHolder.createEmptyContext();
    // Not a UsernamePasswordAuthenticationToken, which is how people are signed in.
    context.setAuthentication(new PreAuthenticatedAuthenticationToken(service, null, List.of()));
    SecurityContextHolder.setContext(context);
    // The error page is a request of its own within this one, and has to know who calls as well.
    new RequestAttributeSecurityContextRepository().saveContext(context, request, response);
  }
}
