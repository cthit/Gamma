package it.chalmers.gamma.web;

import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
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

@Controller
public class SpaController {

  private static final List<String> NOT_PAGES =
      List.of("/api/", RpcDispatcher.PATH, "/images/", "/assets/", "/img/");

  private final SpaShell shell;

  public SpaController(SpaShell shell) {
    this.shell = shell;
  }

  @GetMapping("/**")
  public ResponseEntity<String> page(HttpServletRequest request) {
    String path = RpcDispatcher.pathOf(request);
    if (NOT_PAGES.stream().anyMatch(path::startsWith)
        || !acceptsHtml(request.getHeader(HttpHeaders.ACCEPT))) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return this.shell.page();
  }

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
