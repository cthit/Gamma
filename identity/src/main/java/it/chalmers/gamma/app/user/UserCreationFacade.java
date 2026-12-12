package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.app.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.app.Tokens.CharacterTypes.UPPERCASE;
import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.app.Tokens;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.TimerBlock;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.activation.domain.UserActivationToken;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistrationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class UserCreationFacade {

  private static final String MAIL_POSTFIX = "chalmers.se";

  /** Codes mailed per registration link and day, so that the link can't flood someone's inbox. */
  public static final int MAX_REGISTRATION_CODES = 5;

  /**
   * How long a registration is kept after its email is given at most. It is also deleted when the
   * registration link it was given with expires, which is usually sooner.
   */
  public static final Duration REGISTRATION_VALIDITY = Duration.ofMinutes(15);

  /** Wrong codes per registration link and day. A guess is right with odds of 1 in a million. */
  public static final int MAX_WRONG_REGISTRATION_CODES = 10;

  private static final Logger LOGGER = LoggerFactory.getLogger(UserCreationFacade.class);
  private final AccessGuard accessGuard;
  private final MailService mailService;
  private final UserActivationRepository userActivationRepository;
  private final UserRepository userRepository;
  private final ThrottlingService throttlingService;
  private final AllowListRepository allowListRepository;
  private final PendingRegistrationRepository pendingRegistrations;
  private final TransactionOperations transactions;
  private final String baseUrl;

  public UserCreationFacade(
      AccessGuard accessGuard,
      MailService mailService,
      UserActivationRepository userActivationRepository,
      UserRepository userRepository,
      ThrottlingService throttlingService,
      AllowListRepository allowListRepository,
      PendingRegistrationRepository pendingRegistrations,
      TransactionOperations transactions,
      @Value("${application.base-url}") String baseUrl) {
    this.transactions = transactions;
    this.accessGuard = accessGuard;
    this.mailService = mailService;
    this.userActivationRepository = userActivationRepository;
    this.userRepository = userRepository;
    this.throttlingService = throttlingService;
    this.allowListRepository = allowListRepository;
    this.pendingRegistrations = pendingRegistrations;
    this.baseUrl = baseUrl;
  }

  public void tryToActivateUser(String cidRaw) {
    accessGuard.require(isNotSignedIn());

    TimerBlock.minimum(3000)
        .execute(() -> transactions.executeWithoutResult(status -> activate(cidRaw)));
  }

  private void activate(String cidRaw) {
    Cid cid = new Cid(cidRaw);
    try {
      if (throttlingService.canProceed(cidRaw + "-activation", 3)) {
        UserActivationToken userActivationToken =
            this.userActivationRepository.createActivationToken(cid);
        sendEmail(cid, userActivationToken);
      } else {
        LOGGER.info("Throttling an activation and its email...");
      }
      LOGGER.info("Cid {} has been activated", cid);
    } catch (UserActivationRepository.CidNotAllowedException e) {
      LOGGER.info("Someone tried to activate the cid: {}", cid);
    }
  }

  public UUID createUser(NewUser newUser) throws EmailNotUniqueException, CidNotUniqueException {
    this.accessGuard.require(isAdmin());

    UserId userId = UserId.generate();

    try {
      this.userRepository.create(
          new GammaUser(
              userId,
              new Cid(newUser.cid),
              new Nick(newUser.nick),
              new FirstName(newUser.firstName),
              new LastName(newUser.lastName),
              new AcceptanceYear(newUser.acceptanceYear),
              Language.valueOf(newUser.language),
              new UserExtended(new Email(newUser.email), 0, false, null)),
          new UnencryptedPassword(newUser.password));

      return userId.value();
    } catch (UserRepository.CidAlreadyInUseException e) {
      throw new CidNotUniqueException();
    } catch (UserRepository.EmailAlreadyInUseException e) {
      throw new EmailNotUniqueException();
    }
  }

  /**
   * Mails a code to the email a new account is to have. The rest of the account is only asked for
   * once the code is given to {@link #confirmRegistrationEmail}, and the account can't be created
   * before, so that it never gets an email its owner can't read.
   *
   * @return the id of the pending registration, for the session of the browser that registers
   */
  public String startRegistration(String token, String emailRaw)
      throws TooManyRegistrationCodesException {
    this.accessGuard.require(isNotSignedIn());

    UserActivationToken activationToken = new UserActivationToken(token);
    if (!this.userActivationRepository.isTokenValid(activationToken)) {
      throw new UserActivationRepository.TokenNotActivatedRuntimeException();
    }
    // Kept no longer than the link it can be finished with.
    Instant expiresAt = Instant.now().plus(REGISTRATION_VALIDITY);
    Instant linkExpiresAt =
        this.userActivationRepository.expiresAt(activationToken).orElse(Instant.now());
    if (linkExpiresAt.isBefore(expiresAt)) {
      expiresAt = linkExpiresAt;
    }

    Email email = new Email(emailRaw);
    if (this.userRepository.findId(email).isPresent()) {
      throw new SomePropertyNotUniqueRuntimeException();
    }

    SentCode code = sendCode(token, email);
    String id = Tokens.generate(64, UPPERCASE, LOWERCASE, NUMBERS);
    this.pendingRegistrations.save(
        id, new PendingRegistration(token, email.value(), code, false, expiresAt));
    return id;
  }

  /**
   * The registration of the id, or empty if it is gone. One whose registration link has expired or
   * been used is deleted, since it can't be finished anymore.
   */
  public Optional<RegistrationView> pendingRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());

    return usable(id)
        .map(pending ->
            new RegistrationView(pending.token(), pending.email(), pending.emailConfirmed()));
  }

  /** Mails a new code for the registration, which replaces the one mailed before. */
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
    this.pendingRegistrations.replaceCode(
        id, sendCode(pending.token(), new Email(pending.email())));
  }

  /**
   * Confirms the registration's email if the code is the one mailed to it. Once too many wrong
   * codes have been entered it can't be finished, so it is deleted and its registration link ended.
   */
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
    // Counted up front, so that concurrent guesses can't get past the limit.
    if (this.throttlingService.count(wrongCodesKey) > MAX_WRONG_REGISTRATION_CODES) {
      this.throttlingService.uncount(wrongCodesKey);
      // The link can't be finished anymore, so it is ended along with the email.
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
    this.pendingRegistrations.confirmEmail(id);
  }

  /**
   * Creates the account of a registration whose email has been confirmed, with that email, and
   * deletes the registration.
   */
  @Transactional
  public Registered createAccount(
      String id, NewUserByCode data, String confirmPassword, boolean acceptsUserAgreement)
      throws RegistrationGoneException, EmailNotConfirmedException {
    this.accessGuard.require(isNotSignedIn());

    if (data.password != null && !data.password.equals(confirmPassword)) {
      throw new IllegalArgumentException("Password not confirmed");
    }

    if (!acceptsUserAgreement) {
      throw new IllegalArgumentException("Must accept user agreement");
    }

    PendingRegistration pending = usable(id).orElseThrow(RegistrationGoneException::new);
    if (!pending.emailConfirmed()) {
      throw new EmailNotConfirmedException();
    }

    // Checked before the link is used up.
    Nick nick = new Nick(data.nick);
    FirstName firstName = new FirstName(data.firstName);
    LastName lastName = new LastName(data.lastName);
    AcceptanceYear acceptanceYear = new AcceptanceYear(data.acceptanceYear);
    Language language = Language.valueOf(data.language);
    UnencryptedPassword password =
        data.password == null ? null : new UnencryptedPassword(data.password);

    // The registration can't be used again, whether the account is created or not.
    this.pendingRegistrations.delete(id);

    Cid cid = this.userActivationRepository.useToken(new UserActivationToken(pending.token()));
    UserId userId = UserId.generate();
    try {
      this.userRepository.create(
          new GammaUser(
              userId,
              cid,
              nick,
              firstName,
              lastName,
              acceptanceYear,
              language,
              new UserExtended(new Email(pending.email()), 0, false, null)),
          password);
    } catch (UserRepository.CidAlreadyInUseException
        | UserRepository.EmailAlreadyInUseException e) {
      throw new SomePropertyNotUniqueRuntimeException();
    }

    this.userActivationRepository.removeActivation(cid);
    try {
      this.allowListRepository.remove(cid);
    } catch (AllowListRepository.HasActivationCodeException e) {
      // Its activation was removed just above.
      throw new IllegalStateException("The cid was activated again while registering", e);
    }

    return new Registered(userId.value(), password != null);
  }

  /** Deletes the registration, when it is replaced by a new one. */
  public void discardRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());

    this.pendingRegistrations.delete(id);
  }

  /**
   * Deletes the registration when the user gives it up, and ends its registration link too, so that
   * nothing entered or left in the browser's history can be used to finish it.
   */
  public void cancelRegistration(String id) {
    this.accessGuard.require(isNotSignedIn());

    this.pendingRegistrations.get(id).ifPresent(pending -> endRegistration(id, pending));
    this.pendingRegistrations.delete(id);
  }

  private void endRegistration(String id, PendingRegistration pending) {
    this.pendingRegistrations.delete(id);
    UserActivationToken token = new UserActivationToken(pending.token());
    // Checked first, since a failed useToken would roll back a transaction this runs in.
    if (!this.userActivationRepository.isTokenValid(token)) {
      return;
    }
    try {
      this.userActivationRepository.useToken(token);
    } catch (UserActivationRepository.TokenNotActivatedRuntimeException e) {
      // Expired or used in the meantime.
    }
  }

  private Optional<PendingRegistration> usable(String id) {
    if (id == null) {
      return Optional.empty();
    }
    Optional<PendingRegistration> pending = this.pendingRegistrations.get(id);
    if (pending.isPresent()
        && !this.userActivationRepository.isTokenValid(
            new UserActivationToken(pending.get().token()))) {
      this.pendingRegistrations.delete(id);
      return Optional.empty();
    }
    return pending;
  }

  private static String wrongCodesKey(String token) {
    return "register-email-code:" + new UserActivationToken(token).hashed();
  }

  private SentCode sendCode(String token, Email email) throws TooManyRegistrationCodesException {
    String key = "register-email-mail:" + new UserActivationToken(token).hashed();
    if (!this.throttlingService.canProceed(key, MAX_REGISTRATION_CODES)) {
      LOGGER.info("Throttled the codes mailed for a registration");
      throw new TooManyRegistrationCodesException();
    }

    SentCode sent = SentCode.generate();
    // Not limited per client IP like sendMail, since the limit above already bounds it and many
    // students register from the same network at the start of a semester.
    this.mailService.sendCode(
        email.value(),
        "Confirm your email for the IT division of Chalmers",
        """
        Use this code to confirm your email and finish creating your account:

        %s

        The code is valid for %d minutes. Never share it with anyone.

        If you didn't create an account, someone typed your email by mistake and you can ignore this email.
        """
            .formatted(sent.code(), EmailSignInCodes.VALIDITY.toMinutes()));
    return sent;
  }

  private void sendEmail(Cid cid, UserActivationToken userActivationToken) {
    String to = cid.getValue() + "@" + MAIL_POSTFIX;
    String resetUrl = baseUrl + "/register?token=" + userActivationToken.value();
    String message =
        """
        Follow the link to finish up creating your account.
        The link is valid for 15 minutes.
        %s
        """
            .formatted(resetUrl, resetUrl);

    this.mailService.sendMail(to, "Gamma activation url", message);
  }

  public boolean isValidToken(String token) {
    this.accessGuard.require(isNotSignedIn());

    return this.userActivationRepository.isTokenValid(new UserActivationToken(token));
  }

  /** The details asked for once the email of a new account has been confirmed. */
  public record NewUserByCode(
      String password,
      String nick,
      String firstName,
      String lastName,
      int acceptanceYear,
      String language) {}

  /** A pending registration, as shown to the browser that started it. */
  public record RegistrationView(String token, String email, boolean emailConfirmed) {}

  public record Registered(UUID userId, boolean withPassword) {}

  public record NewUser(
      String password,
      String nick,
      String firstName,
      String lastName,
      String email,
      int acceptanceYear,
      String cid,
      String language) {}

  public static class SomePropertyNotUniqueRuntimeException extends RuntimeException {
    public SomePropertyNotUniqueRuntimeException() {
      super("Please double check your details");
    }
  }

  /** Too many codes have been mailed for the registration today. */
  public static class TooManyRegistrationCodesException extends Exception {}

  public static class WrongRegistrationCodeException extends Exception {}

  public static class RegistrationCodeExpiredException extends Exception {}

  public static class TooManyWrongRegistrationCodesException extends Exception {}

  /** The registration has been finished or given up, or its registration link has expired. */
  public static class RegistrationGoneException extends Exception {}

  public static class ResendTooSoonException extends Exception {}

  public static class EmailNotConfirmedException extends Exception {}

  public static class CidNotUniqueException extends Exception {
    public CidNotUniqueException() {
      super("Cid is already in use");
    }
  }

  public static class EmailNotUniqueException extends Exception {
    public EmailNotUniqueException() {
      super("Email is already in use");
    }
  }
}
