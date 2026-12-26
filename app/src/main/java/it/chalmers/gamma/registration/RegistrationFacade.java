package it.chalmers.gamma.registration;

import static it.chalmers.gamma.access.AccessGuard.isNotSignedIn;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.registration.AccountRegistration.NewUserByCode;
import it.chalmers.gamma.registration.AccountRegistration.Registered;
import it.chalmers.gamma.registration.AccountRegistration.RegistrationConflictException;
import it.chalmers.gamma.signin.EmailSignInCodes.SentCode;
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
  private final UserActivationRepository userActivationRepository;
  private final People accounts;
  private final DailyCounters throttlingService;
  private final AccountRegistration registration;
  private final LinkMailLimit deliveryLimit;
  private final EvenTiming timing;
  private final PendingRegistrationRepository pendingRegistrations;

  public RegistrationFacade(
      AccessGuard accessGuard,
      UserActivationRepository userActivationRepository,
      People accounts,
      DailyCounters throttlingService,
      AccountRegistration registration,
      PendingRegistrationRepository pendingRegistrations,
      LinkMailLimit deliveryLimit,
      EvenTiming timing) {
    this.deliveryLimit = deliveryLimit;
    this.timing = timing;
    this.registration = registration;
    this.accessGuard = accessGuard;
    this.userActivationRepository = userActivationRepository;
    this.accounts = accounts;
    this.throttlingService = throttlingService;
    this.pendingRegistrations = pendingRegistrations;
  }

  public void tryToActivateUser(String cidRaw) {
    accessGuard.require(isNotSignedIn());

    this.timing.run(() -> activate(cidRaw));
  }

  private void activate(String cidRaw) {
    Cid cid = new Cid(cidRaw);
    if (!throttlingService.countUpTo(3, cidRaw + "-activation")) {
      LOGGER.info("Throttling an activation and its email...");
      return;
    }
    if (registration.canActivate(cid) && deliveryLimit.countLink()) registration.activate(cid);
  }

  public String startRegistration(String token, String emailRaw, Optional<String> replaced)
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
    replaced.ifPresent(this::forget);
    pendingRegistrations.save(id, pending);
    if (!registration.mailCode(pending)) {
      pendingRegistrations.delete(id);
      throw new UserActivationRepository.TokenNotActivatedRuntimeException();
    }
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
      if (registration.mailCode(replacement)) return;
      pendingRegistrations.delete(id);
      throw new RegistrationGoneException();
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

    var registered = registration.register(pending, data);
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
    pendingRegistrations.get(id).ifPresent(registration::withdrawCode);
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
    registration.cancel(new UserActivationToken(pending.token()));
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
    if (!this.throttlingService.countUpTo(MAX_REGISTRATION_CODES, key)) {
      LOGGER.info("Throttled the codes mailed for a registration");
      throw new TooManyRegistrationCodesException();
    }

    return key;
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
