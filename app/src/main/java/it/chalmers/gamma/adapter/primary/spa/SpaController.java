package it.chalmers.gamma.adapter.primary.spa;

import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ResponseStatusException;

/**
 * Answers page loads with the web interface. More specific mappings, such as the APIs, images and
 * page controllers that check something first, take precedence, and the static files of the build
 * are served before any controller (see {@code MvcConfig}).
 *
 * <p>Who may open a page is decided by the web security filter chain before this runs, by the
 * page's url, like before the web interface was a single page application.
 *
 * <p>Anything else is not found, like before there was a page for every path: paths of the APIs,
 * which are never pages, and requests that don't accept a page, such as an API client asking for
 * JSON. The error controller then answers them in the form they asked for.
 */
@Controller
public class SpaController {

  /**
   * Paths that only APIs and files use. Their unknown paths are not found, not a page: a script of
   * an earlier build that is gone after a deploy must fail to load, not load a page instead.
   */
  private static final List<String> NOT_PAGES =
      List.of("/api/", RpcDispatcher.PATH, "/images/", "/assets/", "/img/");

  private final SpaShell shell;

  public SpaController(SpaShell shell) {
    this.shell = shell;
  }

  @GetMapping("/**")
  public ResponseEntity<String> page(HttpServletRequest request) {
    // Decoded and normalised, like the mappings and security rules match it, so that /%61pi/ is
    // an api path here as well.
    String path = RpcDispatcher.pathOf(request);
    if (NOT_PAGES.stream().anyMatch(path::startsWith)
        || !acceptsHtml(request.getHeader(HttpHeaders.ACCEPT))) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return this.shell.page();
  }

  /** Whether a request with this Accept header takes a page, like {@code produces = text/html}. */
  static boolean acceptsHtml(String accept) {
    if (accept == null || accept.isBlank()) {
      return true;
    }
    try {
      return MediaType.parseMediaTypes(accept).stream()
          .anyMatch(type -> type.includes(MediaType.TEXT_HTML) && type.getQualityValue() > 0);
    } catch (InvalidMediaTypeException e) {
      return false;
    }
  }
}
