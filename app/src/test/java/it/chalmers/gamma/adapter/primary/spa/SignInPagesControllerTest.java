package it.chalmers.gamma.adapter.primary.spa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.MailedCode;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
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

  private final List<Optional<MailedCode>> answers = new ArrayList<>();

  private String address = "old@example.org";

  private final EmailSignInCodes codes =
      new EmailSignInCodes(
          null,
          () -> (Actor.SigningIn) () -> UserId.valueOf(USER),
          null,
          null,
          id -> Optional.of(account())) {
        @Override
        public Optional<MailedCode> send(UserId userId, String sessionId) {
          assertEquals(USER, userId.value().toString());
          return answers.removeFirst();
        }
      };

  private GammaUser account() {
    return new GammaUser(
        UserId.valueOf(USER),
        new Cid("alice"),
        new Nick("alice"),
        new FirstName("Test"),
        new LastName("Person"),
        new AcceptanceYear(2020),
        Language.EN,
        new UserExtended(new Email(this.address), 0, false, null));
  }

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
    MailedCode mailed =
        new MailedCode(new SentCode("123456", Instant.now().minusSeconds(60)), this.address);
    PendingEmailCode.save(session, USER, mailed);

    this.answers.add(Optional.empty());
    assertEquals("/login/email?not-sent", resend(session));
    assertEquals(Optional.of(mailed), PendingEmailCode.get(session, USER));

    MailedCode next = new MailedCode(new SentCode("654321", Instant.now()), this.address);
    this.answers.add(Optional.of(next));
    assertEquals("/login/email?resent", resend(session));
    assertEquals(Optional.of(next), PendingEmailCode.get(session, USER));

    assertEquals("/login/email?wait", resend(session));
    assertEquals(Optional.of(next), PendingEmailCode.get(session, USER));
  }

  @Test
  void aCodeMailedToAnAddressTheAccountNoLongerHasIsReplacedWithoutWaiting() throws Exception {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(USER, null));
    MockHttpSession session = new MockHttpSession();
    PendingEmailCode.save(
        session, USER, new MailedCode(new SentCode("123456", Instant.now()), this.address));
    assertEquals("/login/email?wait", resend(session));

    this.address = "corrected@example.org";
    MailedCode next = new MailedCode(new SentCode("654321", Instant.now()), this.address);
    this.answers.add(Optional.of(next));

    assertEquals("/login/email?resent", resend(session));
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
