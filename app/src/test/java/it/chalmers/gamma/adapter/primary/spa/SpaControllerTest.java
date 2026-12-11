package it.chalmers.gamma.adapter.primary.spa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class SpaControllerTest {

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new SpaController(new SpaShell()), new ApiController())
          .build();

  @RestController
  static class ApiController {
    @GetMapping("/api/info/v1/known")
    String known() {
      return "{}";
    }
  }

  @Test
  void answersPageLoadsWithTheWebInterface() throws Exception {
    MvcResult page = request("/me/security", "text/html,application/xhtml+xml,*/*;q=0.8");
    assertEquals(200, page.getResponse().getStatus());
    assertTrue(page.getResponse().getContentType().startsWith(MediaType.TEXT_HTML_VALUE));

    assertEquals(200, request("/groups/abc", "*/*").getResponse().getStatus());
    assertEquals(200, request("/", null).getResponse().getStatus());
  }

  @Test
  void unknownPathsAreNotFoundForClientsThatDontTakeAPage() throws Exception {
    // Not 406: the error controller answers them with a JSON error, like any unknown path.
    assertEquals(404, request("/does-not-exist", "application/json").getResponse().getStatus());
    assertEquals(404, request("/me", "text/html;q=0, application/json").getResponse().getStatus());
    assertEquals(404, request("/me", "not a media type").getResponse().getStatus());
  }

  @Test
  void unknownPathsOfTheApisAreNeverAPage() throws Exception {
    assertEquals(
        404, request("/api/info/v1/does-not-exist", "text/html").getResponse().getStatus());
    assertEquals(404, request("/rpc/does-not-exist", "text/html").getResponse().getStatus());
    assertEquals(404, request("/images/does-not-exist", "*/*").getResponse().getStatus());
    assertEquals(200, request("/api/info/v1/known", "application/json").getResponse().getStatus());
  }

  @Test
  void encodedPathsOfTheApisAreNeverAPageEither() throws Exception {
    for (String path :
        new String[] {
          "/%61pi/info/v1/does-not-exist",
          "/%72pc/gamma.web.v1.SessionService/GetSession",
          "/rp%63/gamma.web.v1.SessionService/GetSession",
          "/%69mages/does-not-exist",
        }) {
      assertEquals(404, request(path, "text/html").getResponse().getStatus(), path);
    }
  }

  @Test
  void missingFilesOfTheBuildAreNotFound() throws Exception {
    // A script of an earlier build, after a deploy: it must fail to load, not load a page.
    assertEquals(404, request("/assets/index-0ld.js", "*/*").getResponse().getStatus());
    assertEquals(404, request("/assets/index-0ld.css", "text/css,*/*").getResponse().getStatus());
    assertEquals(404, request("/img/gone.svg", "*/*").getResponse().getStatus());
    assertEquals(404, request("/%61ssets/index-0ld.js", "*/*").getResponse().getStatus());
  }

  @Test
  void acceptsHtmlLikeProducesTextHtml() {
    assertTrue(SpaController.acceptsHtml(null));
    assertTrue(SpaController.acceptsHtml(""));
    assertTrue(SpaController.acceptsHtml("text/*"));
    assertFalse(SpaController.acceptsHtml("application/json"));
    assertFalse(SpaController.acceptsHtml("text/html;q=0"));
  }

  private MvcResult request(String path, String accept) throws Exception {
    // As a URI, so that what is encoded in it stays encoded.
    var request = get(URI.create(path));
    if (accept != null) {
      request.header("Accept", accept);
    }
    return this.mvc.perform(request).andReturn();
  }
}
