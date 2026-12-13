package it.chalmers.gamma.app.user.registration;

import static it.chalmers.gamma.app.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.app.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.app.Tokens.CharacterTypes.UPPERCASE;
import static it.chalmers.gamma.app.authentication.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.app.Tokens;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.TimerBlock;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.LinkDeliveryLimit;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.activation.domain.UserActivationToken;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.registration.AccountRegistration.NewUserByCode;
import it.chalmers.gamma.app.user.registration.AccountRegistration.Registered;
import it.chalmers.gamma.app.user.registration.AccountRegistration.RegistrationConflictException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class RegistrationFacade {

  public static final int MAX_REGISTRATION_CODES = 5;

  public static final Duration REGISTRATION_VALIDITY = Duration.ofMinutes(15);

  public static final int MAX_WRONG_REGISTRATION_CODES = 10;

  private static final Logger LOGGER = LoggerFactory.getLogger(RegistrationFacade.class);
  private final AccessGuard accessGuard;
  private final MailService mailService;
  private final UserActivationRepository userActivationRepository;
  private final AccountLookup accounts;
  private final ThrottlingService throttlingService;
  private final AccountRegistration registration;
  private final LinkDeliveryLimit deliveryLimit;
  private final PendingRegistrationRepository pendingRegistrations;

  public RegistrationFacade(
      AccessGuard accessGuard,
      MailService mailService,
      UserActivationRepository userActivationRepository,
      AccountLookup accounts,
      ThrottlingService throttlingService,
      AccountRegistration registration,
      PendingRegistrationRepository pendingRegistrations,
      LinkDeliveryLimit deliveryLimit) {
    this.deliveryLimit = deliveryLimit;
    this.registration = registration;
    this.accessGuard = accessGuard;
    this.mailService = mailService;
    this.userActivationRepository = userActivationRepository;
    this.accounts = accounts;
    this.throttlingService = throttlingService;
    this.pendingRegistrations = pendingRegistrations;
  }

  public void tryToActivateUser(String cidRaw) {
    accessGuard.require(isNotSignedIn());

    TimerBlock.minimum(3000).execute(() -> activate(cidRaw));
  }

  private void activate(String cidRaw) {
    Cid cid = new Cid(cidRaw);
    if (!throttlingService.canProceed(cidRaw + "-activation", 3)) {
      LOGGER.info("Throttling an activation and its email...");
      return;
    }
    if (registration.canActivate(cid) && deliveryLimit.reserve()) registration.activate(cid);
  }

  public String startRegistration(String token, String emailRaw)
      throws TooManyRegistrationCodesException {
    this.accessGuard.require(isNotSignedIn());

    UserActivationToken activationToken = new UserActivationToken(token);
    var linkExpiresAt =
        userActivationRepository
            .validUntil(activationToken)
            .orElseThrow(UserActivationRepository.TokenNotActivatedRuntimeException::new);
    var limit = Instant.now().plus(REGISTRATION_VALIDITY);
    var expiresAt = linkExpiresAt.isBefore(limit) ? linkExpiresAt : limit;

    Email email = new Email(emailRaw);
    if (accounts.findId(email).isPresent()) {
      throw new RegistrationConflictException();
    }

    String id = Tokens.generate(64, UPPERCASE, LOWERCASE, NUMBERS);
    reserveCode(token);
    var pending =
        new PendingRegistration(token, email.value(), SentCode.generate(), false, expiresAt);
    pendingRegistrations.save(id, pending);
    mailCode(id, pending);
    return id;
  }

  public Optional<RegistrationView> pendingRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());

    return Optional.ofNullable(id)
        .flatMap(this.pendingRegistrations::get)
        .filter(this::canStillFinish)
        .map(pending ->
            new RegistrationView(pending.token(), pending.email(), pending.emailConfirmed()));
  }

  public void resendRegistrationCode(String id)
      throws TooManyRegistrationCodesException, RegistrationGoneException, ResendTooSoonException {
    this.accessGuard.require(isNotSignedIn());

    PendingRegistration pending = usable(id).orElseThrow(RegistrationGoneException::new);
    if (pending.emailConfirmed()) {
      return;
    }
    if (!pending.code().canResend(Instant.now())) {
      throw new ResendTooSoonException();
    }
    var reservation = reserveCode(pending.token());
    var replacement = pending.withCode(SentCode.generate());
    if (pendingRegistrations.replaceCode(id, pending.code(), replacement.code())) {
      mailCode(id, replacement);
      return;
    }
    throttlingService.uncount(reservation);
    if (pendingRegistrations.get(id).isEmpty()) throw new RegistrationGoneException();
  }

  public void confirmRegistrationEmail(String id, String code)
      throws WrongRegistrationCodeException,
          RegistrationCodeExpiredException,
          TooManyWrongRegistrationCodesException,
          RegistrationGoneException {
    this.accessGuard.require(isNotSignedIn());

    PendingRegistration pending = usable(id).orElseThrow(RegistrationGoneException::new);
    if (pending.emailConfirmed()) {
      return;
    }

    String wrongCodesKey = wrongCodesKey(pending.token());
    if (this.throttlingService.count(wrongCodesKey) > MAX_WRONG_REGISTRATION_CODES) {
      this.throttlingService.uncount(wrongCodesKey);
      endRegistration(id, pending);
      throw new TooManyWrongRegistrationCodesException();
    }
    if (pending.code().isExpired(Instant.now())) {
      this.throttlingService.uncount(wrongCodesKey);
      throw new RegistrationCodeExpiredException();
    }
    if (!pending.code().matches(code)) {
      throw new WrongRegistrationCodeException();
    }
    this.throttlingService.uncount(wrongCodesKey);
    if (!pendingRegistrations.confirmEmail(id, pending.code())) {
      var latest = pendingRegistrations.get(id).orElseThrow(RegistrationGoneException::new);
      if (!latest.emailConfirmed()) throw new WrongRegistrationCodeException();
    }
  }

  public Registered createAccount(
      String id, NewUserByCode data, String confirmPassword, boolean acceptsUserAgreement)
      throws RegistrationGoneException, EmailNotConfirmedException {
    this.accessGuard.require(isNotSignedIn());

    if (data.password() != null && !data.password().equals(confirmPassword)) {
      throw new IllegalArgumentException("Password not confirmed");
    }

    if (!acceptsUserAgreement) {
      throw new IllegalArgumentException("Must accept user agreement");
    }

    PendingRegistration pending = usable(id).orElseThrow(RegistrationGoneException::new);
    if (!pending.emailConfirmed()) {
      throw new EmailNotConfirmedException();
    }

    var registered = registration.register(id, pending, data);
    clearConsumed(id);
    return registered;
  }

  public void discardRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());

    forget(id);
  }

  public void cancelRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());
    this.pendingRegistrations
        .get(id)
        .ifPresentOrElse(pending -> endRegistration(id, pending), () -> forget(id));
  }

  private void forget(String id) {
    this.mailService.cancelChallenge(new Challenge(Flow.REGISTRATION, id));
    pendingRegistrations.delete(id);
  }

  private void clearConsumed(String id) {
    try {
      pendingRegistrations.delete(id);
    } catch (DataAccessException unavailable) {
      LOGGER.warn("Pending registration could not be removed before its expiry");
    }
  }

  private void endRegistration(String id, PendingRegistration pending) {
    registration.cancel(id, new UserActivationToken(pending.token()));
    clearConsumed(id);
  }

  private Optional<PendingRegistration> usable(String id) {
    if (id == null) {
      return Optional.empty();
    }
    Optional<PendingRegistration> pending = this.pendingRegistrations.get(id);
    if (pending.isPresent() && !canStillFinish(pending.get())) {
      forget(id);
      return Optional.empty();
    }
    return pending;
  }

  private boolean canStillFinish(PendingRegistration pending) {
    return this.userActivationRepository.isTokenValid(new UserActivationToken(pending.token()));
  }

  private static String wrongCodesKey(String token) {
    return "register-email-code:" + new UserActivationToken(token).hashed();
  }

  private String reserveCode(String token) throws TooManyRegistrationCodesException {
    String key = "register-email-mail:" + new UserActivationToken(token).hashed();
    if (!this.throttlingService.canProceed(key, MAX_REGISTRATION_CODES)) {
      LOGGER.info("Throttled the codes mailed for a registration");
      throw new TooManyRegistrationCodesException();
    }

    return key;
  }

  private void mailCode(String id, PendingRegistration pending) {
    var now = Instant.now();
    var untilRegistrationEnds = Duration.between(now, pending.expiresAt());
    var code = pending.code().usableFor(now);
    var usableFor = code.compareTo(untilRegistrationEnds) < 0 ? code : untilRegistrationEnds;
    long minutes = Math.max(1, usableFor.plusSeconds(59).toMinutes());
    this.mailService.sendChallenge(
        new Challenge(Flow.REGISTRATION, id),
        pending.email(),
        "Confirm your email for the IT division of Chalmers",
        """
        Use this code to confirm your email and finish creating your account:

        %s

        The code is valid for %s. Never share it with anyone.

        If you didn't create an account, someone typed your email by mistake and you can ignore this email.
        """
            .formatted(pending.code().code(), minutes == 1 ? "1 minute" : minutes + " minutes"),
        usableFor);
  }

  public boolean isValidToken(String token) {
    this.accessGuard.require(isNotSignedIn());

    return this.userActivationRepository.isTokenValid(new UserActivationToken(token));
  }

  public record RegistrationView(String token, String email, boolean emailConfirmed) {}

  public static class TooManyRegistrationCodesException extends Exception {}

  public static class WrongRegistrationCodeException extends Exception {}

  public static class RegistrationCodeExpiredException extends Exception {}

  public static class TooManyWrongRegistrationCodesException extends Exception {}

  public static class RegistrationGoneException extends Exception {}

  public static class ResendTooSoonException extends Exception {}

  public static class EmailNotConfirmedException extends Exception {}

  public static class CidNotUniqueException extends Exception {
    public CidNotUniqueException() {
      super("Cid is already in use");
    }
  }
}
