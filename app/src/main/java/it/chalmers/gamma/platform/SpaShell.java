package it.chalmers.gamma.platform;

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
 * The page that the web interface runs in. Every address of the web answers with it, and React then
 * decides what to show.
 */
@Component
public class SpaShell {

  private static final String INDEX = "web/index.html";

  public static final String SHELL_HEADER = "X-Gamma-Shell";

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

  public enum ErrorKind {
    NOT_FOUND("not-found"),
    NO_ACCESS_TO_CLIENT("no-access-to-client"),
    ERROR("error");

    private final String value;

    ErrorKind(String value) {
      this.value = value;
    }
  }

  /** The same page, where React reads what went wrong and shows it. */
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

  private static ResponseEntity<String> document(ResponseEntity.BodyBuilder answer, String body) {
    return answer
        .header(SHELL_HEADER, "page")
        .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
        .header("X-Content-Type-Options", "nosniff")
        .header("X-Frame-Options", "DENY")
        .contentType(MediaType.TEXT_HTML)
        .cacheControl(CacheControl.noStore())
        .body(body);
  }

  private static String meta(String name, String content) {
    return "<meta name=\"" + name + "\" content=\"" + HtmlUtils.htmlEscape(content) + "\">";
  }

  /** Kept once it is found, since it does not change while Gamma runs. */
  private String index() {
    String current = this.index;
    if (current == null) {
      ClassPathResource resource = new ClassPathResource(INDEX);
      if (!resource.exists()) {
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
