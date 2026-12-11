package it.chalmers.gamma.adapter.primary.spa;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * The page of the web interface, {@code index.html} of the Vite build. Every page of Gamma is this
 * same document, and the web interface renders the page of the url. Page controllers that need to
 * check something first, such as the sign-in steps, answer with {@link #page()} once done.
 */
@Component
public class SpaShell {

  private static final String INDEX = "web/index.html";

  /**
   * Marks Gamma's answers that are this page, and only those. {@code pnpm dev} answers them with
   * Vite's page instead, and passes every other answer on as it is (see web/vite.config.ts).
   */
  public static final String SHELL_HEADER = "X-Gamma-Shell";

  /**
   * The Content Security Policy of the web interface. Nothing is allowed unless named: scripts,
   * styles, images, fonts and calls only come from Gamma itself, and nothing inline is allowed, not
   * even with a nonce or hash. Trusted Types stop any script from writing HTML into the page.
   *
   * <p>{@code form-action} is left out: signing in ends with the browser following a redirect to
   * the client that asked for the sign-in, on any site, and browsers check those redirects against
   * {@code form-action} too.
   */
  public static final String CONTENT_SECURITY_POLICY =
      String.join(
          "; ",
          "default-src 'none'",
          "script-src 'self'",
          "style-src 'self'",
          "img-src 'self'",
          "font-src 'self'",
          "connect-src 'self'",
          "manifest-src 'self'",
          "base-uri 'none'",
          "frame-ancestors 'none'",
          "require-trusted-types-for 'script'",
          "trusted-types 'none'");

  private volatile String index;

  public ResponseEntity<String> page() {
    return document(ResponseEntity.ok(), index());
  }

  /** What the web interface shows instead of the page of the url when Gamma answers an error. */
  public enum ErrorKind {
    NOT_FOUND("not-found"),
    NO_ACCESS_TO_CLIENT("no-access-to-client"),
    ERROR("error");

    private final String value;

    ErrorKind(String value) {
      this.value = value;
    }
  }

  /**
   * The page with an error status. The web interface reads the error from meta tags, as the Content
   * Security Policy allows no inline scripts. The message is only for admins, as it can reveal how
   * Gamma works.
   */
  public ResponseEntity<String> error(
      HttpStatusCode status, String reason, ErrorKind kind, String adminMessage) {
    StringBuilder meta =
        new StringBuilder()
            .append(meta("gamma-error-status", String.valueOf(status.value())))
            .append(meta("gamma-error-reason", reason))
            .append(meta("gamma-error-kind", kind.value));
    if (adminMessage != null) {
      meta.append(meta("gamma-error-message", adminMessage));
    }
    return document(ResponseEntity.status(status), index().replace("</head>", meta + "</head>"));
  }

  /**
   * The page with the headers of the document, its policy first. The page sets them itself, so that
   * it never goes out without them, whichever security filter chain took the request, or none: an
   * error page is dispatched after the chain that took the request has written its headers, or
   * without any chain once the firewall turned the request away.
   */
  private static ResponseEntity<String> document(ResponseEntity.BodyBuilder answer, String body) {
    return answer
        .header(SHELL_HEADER, "page")
        .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
        .header("X-Content-Type-Options", "nosniff")
        .header("X-Frame-Options", "DENY")
        .contentType(MediaType.TEXT_HTML)
        // The document names the current build's scripts, so it must always be fetched again.
        .cacheControl(CacheControl.noStore())
        .body(body);
  }

  private static String meta(String name, String content) {
    return "<meta name=\"" + name + "\" content=\"" + HtmlUtils.htmlEscape(content) + "\">";
  }

  private String index() {
    String current = this.index;
    if (current == null) {
      ClassPathResource resource = new ClassPathResource(INDEX);
      if (!resource.exists()) {
        // With a head, so that error pages get their meta tags, which pnpm dev reads (see
        // web/vite.config.ts).
        return "<!doctype html><html><head><title>Gamma</title></head><body><p>The web interface"
            + " was not built. Run <code>pnpm dev</code> in /web, or build without -PskipWeb."
            + "</body></html>";
      }
      try (InputStream in = resource.getInputStream()) {
        current = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      this.index = current;
    }
    return current;
  }
}
