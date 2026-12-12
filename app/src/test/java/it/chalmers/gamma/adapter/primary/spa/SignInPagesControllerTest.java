package it.chalmers.gamma.adapter.primary.spa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.signin.PendingEmailCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SignInPagesControllerTest {

  private static final String USER = "6f1c3c3e-6c41-4f43-9d1b-2f0a3a8f2d11";

  private final List<Optional<SentCode>> answers = new ArrayList<>();

  private final EmailSignInCodes codes =
      new EmailSignInCodes(null, null, null, null) {
        @Override
        public Optional<SentCode> send(UserId userId, String sessionId) {
          assertEquals(USER, userId.value().toString());
          return answers.removeFirst();
        }
      };

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new SignInPagesController(
                  this.codes, null, null, null, null, null, null, new SpaShell()))
          .build();

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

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

  @Test
  void aResendRefusedByTheDailyLimitKeepsTheCodeAlreadyMailed() throws Exception {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(USER, null));
    MockHttpSession session = new MockHttpSession();
    SentCode mailed = new SentCode("123456", Instant.now().minusSeconds(60));
    PendingEmailCode.save(session, USER, mailed);

    this.answers.add(Optional.empty());
    assertEquals("/login/email?not-sent", resend(session));
    assertEquals(Optional.of(mailed), PendingEmailCode.get(session, USER));

    SentCode next = new SentCode("654321", Instant.now());
    this.answers.add(Optional.of(next));
    assertEquals("/login/email?resent", resend(session));
    assertEquals(Optional.of(next), PendingEmailCode.get(session, USER));

    assertEquals("/login/email?wait", resend(session));
    assertEquals(Optional.of(next), PendingEmailCode.get(session, USER));
  }

  private String resend(MockHttpSession session) throws Exception {
    return this.mvc
        .perform(post("/login/email/resend").session(session))
        .andReturn()
        .getResponse()
        .getRedirectedUrl();
  }
}
