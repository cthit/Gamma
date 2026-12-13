package it.chalmers.gamma.adapter.primary.rpc.signin;

import static it.chalmers.gamma.adapter.primary.rpc.signin.RpcTestSupport.callFrom;
import static it.chalmers.gamma.adapter.primary.rpc.signin.RpcTestSupport.invalidFields;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.user.registration.AccountRegistration.NewUserByCode;
import it.chalmers.gamma.app.user.registration.AccountRegistration.Registered;
import it.chalmers.gamma.app.user.registration.RegistrationFacade;
import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountResponse;
import it.chalmers.gamma.rpc.v1.GetEmailConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationResponse;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class RegistrationRpcTest {

  private static final String TOKEN = "registration-link-token";

  private final Registrations registrations = new Registrations();
  private final RegistrationRpc rpc = new RegistrationRpc(this.registrations, null, null);
  private final MockHttpServletRequest browser = new MockHttpServletRequest();

  @AfterEach
  void reset() {
    RpcTestSupport.reset();
  }

  @Test
  void anInvalidCidIsNotActivated() {
    callFrom(this.browser);

    assertEquals(
        List.of("cid"),
        invalidFields(
            () -> this.rpc.activateCid(ActivateCidRequest.newBuilder().setCid("x1").build())));
    assertTrue(this.registrations.activated.isEmpty());
  }

  @Test
  void theEmailIsOnlyShownToTheBrowserThatGaveIt() {
    callFrom(this.browser);
    this.rpc.startRegistration(start("given@example.org"));

    callFrom(this.browser);
    assertEquals("given@example.org", this.rpc.getEmailConfirmation(confirmation()).getEmail());
    assertEquals("/register/confirm-email", registration(TOKEN, false).getLocation());
    assertEquals("given@example.org", registration(TOKEN, true).getEmail().getEmail());

    MockHttpServletRequest other = new MockHttpServletRequest();
    callFrom(other);
    assertEquals("/activate-cid", this.rpc.getEmailConfirmation(confirmation()).getLocation());
    assertEquals("", this.rpc.getEmailConfirmation(confirmation()).getEmail());
    callFrom(other);
    assertEquals("", registration(TOKEN, false).getEmail().getEmail());
  }

  @Test
  void anUnknownLinkIsBad() {
    callFrom(this.browser);

    assertTrue(registration("unknown", false).hasBadLink());
    assertTrue(registration("", false).hasBadLink());
  }

  @Test
  void theEmailIsCheckedBeforeARegistrationStarts() {
    callFrom(this.browser);

    assertEquals(List.of("email"), invalidFields(() -> this.rpc.startRegistration(start("nope"))));
    assertTrue(this.registrations.pending.isEmpty());
  }

  @Test
  void theAccountIsCheckedBeforeItIsCreated() {
    confirmedRegistration();

    callFrom(this.browser);
    assertEquals(
        List.of("nick", "password", "confirmPassword"),
        invalidFields(() ->
            this.rpc.createAccount(
                account().setNick("").setSignInMethod("password").setPassword("short").build())));
    assertFalse(this.registrations.created);
  }

  @Test
  void anUnknownLanguageIsAnErrorOfItsField() {
    confirmedRegistration();

    for (String language : List.of("", "DE", "en", "SV ")) {
      callFrom(this.browser);
      assertEquals(
          List.of("language"),
          invalidFields(() -> this.rpc.createAccount(account().setLanguage(language).build())),
          language);
    }
    assertFalse(this.registrations.created);
  }

  @Test
  void startingOverReplacesTheRegistrationOfThisBrowser() {
    callFrom(this.browser);
    this.rpc.startRegistration(start("given@example.org"));
    callFrom(this.browser);
    this.rpc.startRegistration(start("other@example.org"));

    assertEquals(Set.of("registration-2"), this.registrations.pending.keySet());
    assertEquals(List.of(), this.registrations.discarded);
  }

  @Test
  void anotherLinkGivesUpTheRegistrationOfThisBrowser() {
    confirmedRegistration();

    callFrom(this.browser);
    CreateAccountResponse response =
        this.rpc.createAccount(account().setToken("another-link").build());

    assertTrue(response.hasBadLink());
    assertFalse(this.registrations.created);
    assertEquals(List.of("registration-1"), this.registrations.discarded);
    callFrom(this.browser);
    assertEquals("/activate-cid", this.rpc.getEmailConfirmation(confirmation()).getLocation());
  }

  @Test
  void anAccountIsOnlyCreatedOnceTheEmailIsConfirmed() {
    callFrom(this.browser);
    this.rpc.startRegistration(start("given@example.org"));

    callFrom(this.browser);
    assertEquals(
        "/register/confirm-email", this.rpc.createAccount(account().build()).getLocation());
    assertFalse(this.registrations.created);
  }

  private void confirmedRegistration() {
    callFrom(this.browser);
    this.rpc.startRegistration(start("given@example.org"));
    this.registrations.pending.replaceAll(
        (id, view) -> new RegistrationFacade.RegistrationView(view.token(), view.email(), true));
  }

  private GetRegistrationResponse registration(String token, boolean changeEmail) {
    return this.rpc.getRegistration(
        GetRegistrationRequest.newBuilder().setToken(token).setChangeEmail(changeEmail).build());
  }

  private static StartRegistrationRequest start(String email) {
    return StartRegistrationRequest.newBuilder().setToken(TOKEN).setEmail(email).build();
  }

  private static GetEmailConfirmationRequest confirmation() {
    return GetEmailConfirmationRequest.getDefaultInstance();
  }

  private static CreateAccountRequest.Builder account() {
    return CreateAccountRequest.newBuilder()
        .setToken(TOKEN)
        .setSignInMethod("passkey")
        .setNick("nick")
        .setFirstName("First")
        .setLastName("Last")
        .setAcceptanceYear(2020)
        .setLanguage("EN")
        .setAcceptUserAgreement(true);
  }

  private static final class Registrations extends RegistrationFacade {

    private final List<String> activated = new ArrayList<>();
    private final Map<String, RegistrationView> pending = new HashMap<>();
    private final List<String> discarded = new ArrayList<>();
    private boolean created;
    private int started;

    Registrations() {
      super(null, null, null, null, null, null, null);
    }

    @Override
    public void tryToActivateUser(String cid) {
      this.activated.add(cid);
    }

    @Override
    public boolean isValidToken(String token) {
      return TOKEN.equals(token);
    }

    @Override
    public String startRegistration(String token, String email, Optional<String> replaced) {
      replaced.ifPresent(this.pending::remove);
      String id = "registration-" + ++this.started;
      this.pending.put(id, new RegistrationView(token, email, false));
      return id;
    }

    @Override
    public Optional<RegistrationView> pendingRegistration(String id) {
      return Optional.ofNullable(this.pending.get(id));
    }

    @Override
    public void discardRegistration(String id) {
      this.discarded.add(id);
      this.pending.remove(id);
    }

    @Override
    public Registered createAccount(
        String id, NewUserByCode data, String confirmPassword, boolean acceptsUserAgreement)
        throws EmailNotConfirmedException {
      if (!this.pending.get(id).emailConfirmed()) {
        throw new EmailNotConfirmedException();
      }
      this.created = true;
      return new Registered(java.util.UUID.randomUUID(), data.password() != null);
    }
  }
}
