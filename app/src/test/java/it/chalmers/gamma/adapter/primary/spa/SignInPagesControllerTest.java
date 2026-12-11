package it.chalmers.gamma.adapter.primary.spa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SignInPagesControllerTest {

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new SignInPagesController(null, null, null, null, null, null, null, new SpaShell()))
          .build();

  /** The page tells that a recovery link without its token doesn't work, rather than a 400. */
  @Test
  void anAdminRecoveryLinkWithoutItsTokenIsAPage() throws Exception {
    for (String url : new String[] {"/admin-recovery", "/admin-recovery?token=abc"}) {
      MockHttpServletResponse response =
          this.mvc.perform(get(url).accept("text/html")).andReturn().getResponse();
      assertEquals(200, response.getStatus(), url);
      assertEquals("no-store", response.getHeader("Cache-Control"), url);
      assertEquals("no-referrer", response.getHeader("Referrer-Policy"), url);
    }
  }
}
