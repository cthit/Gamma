package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.Struct;
import com.google.protobuf.util.JsonFormat;
import it.chalmers.gamma.rpc.v1.Redirect;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;

/**
 * A call whose CSRF token is no longer the session's is told to load its page again, for a new
 * token. The web interface does that only once for a page, so the answer must say that it is such a
 * reload, and not a sign-in step.
 */
class SignInAccessDeniedHandlerTest {

  @Test
  void aCallWithAStaleTokenLoadsItsPageAgainForANewOne() throws Exception {
    Redirect redirect = redirectOf(csrfDenied("/groups?q=1"));

    assertEquals("/groups?q=1", redirect.getLocation());
    assertTrue(redirect.getReload());
  }

  @Test
  void aPageOfAnotherSiteIsNeverLoaded() throws Exception {
    Redirect redirect = redirectOf(csrfDenied("https://evil.example/"));

    assertEquals("/", redirect.getLocation());
    assertTrue(redirect.getReload());
  }

  @Test
  void aSignInStepIsNoReload() throws Exception {
    MockHttpServletRequest request = call();
    MockHttpServletResponse response = new MockHttpServletResponse();

    PageRedirects.redirect(request, response, "/login/totp");

    Redirect redirect = redirectOf(response);
    assertEquals("/login/totp", redirect.getLocation());
    assertFalse(redirect.getReload());
  }

  @Test
  void aRequestOtherThanACallWithAStaleTokenIsRefusedAsACsrfFailure() throws Exception {
    MockHttpServletRequest request = passkeyRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();

    new SignInAccessDeniedHandler(null)
        .handle(
            request,
            response,
            new InvalidCsrfTokenException(
                new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"), "stale"));

    assertEquals(403, response.getStatus());
    assertEquals("true", response.getHeader(SignInAccessDeniedHandler.CSRF_REJECTED_HEADER));
  }

  @Test
  void anyOtherRefusalIsNoCsrfFailure() throws Exception {
    MockHttpServletRequest request = passkeyRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();

    new SignInAccessDeniedHandler(null)
        .handle(request, response, new AccessDeniedException("denied"));

    assertNull(response.getHeader(SignInAccessDeniedHandler.CSRF_REJECTED_HEADER));
  }

  private static MockHttpServletRequest passkeyRequest() {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/webauthn/register/options");
    request.setServletPath("/webauthn/register/options");
    return request;
  }

  private static MockHttpServletResponse csrfDenied(String page) throws Exception {
    MockHttpServletRequest request = call();
    request.addHeader(PageRedirects.PAGE_HEADER, page);
    MockHttpServletResponse response = new MockHttpServletResponse();
    new SignInAccessDeniedHandler(null)
        .handle(
            request,
            response,
            new InvalidCsrfTokenException(
                new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"), "stale"));
    return response;
  }

  private static MockHttpServletRequest call() {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.GroupsService/GetGroupsOverview");
    request.setServletPath("/rpc/gamma.web.v1.GroupsService/GetGroupsOverview");
    return request;
  }

  private static Redirect redirectOf(MockHttpServletResponse response) throws Exception {
    Struct.Builder body = Struct.newBuilder();
    JsonFormat.parser().merge(response.getContentAsString(), body);
    assertEquals("unauthenticated", body.getFieldsOrThrow("code").getStringValue());
    Struct detail = body.getFieldsOrThrow("details").getListValue().getValues(0).getStructValue();
    assertEquals("gamma.web.v1.Redirect", detail.getFieldsOrThrow("type").getStringValue());
    return Redirect.parseFrom(
        Base64.getDecoder().decode(detail.getFieldsOrThrow("value").getStringValue()));
  }
}
