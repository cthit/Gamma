package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.people.UnencryptedPassword;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountRegistration {
  private static final String MAIL_POSTFIX = "chalmers.se";
  private final UserActivationRepository userActivationRepository;
  private final AllowListRepository allowListRepository;
  private final UserRepository userRepository;
  private final MailService mailService;
  private final String baseUrl;

  public AccountRegistration(
      UserActivationRepository activations,
      AllowListRepository allowList,
      UserRepository users,
      MailService mail,
      @Value("${application.base-url}") String baseUrl) {
    this.userActivationRepository = activations;
    this.allowListRepository = allowList;
    this.userRepository = users;
    this.mailService = mail;
    this.baseUrl = baseUrl;
  }

  public boolean canActivate(Cid cid) {
    return allowListRepository.isAllowed(cid);
  }

  @Transactional
  public void activate(Cid cid) {
    userActivationRepository
        .createActivationToken(cid)
        .ifPresent(token -> {
          mailService.cancelChallenge(new Challenge(Flow.REGISTRATION, cid.value()));
          sendEmail(cid, token);
        });
  }

  @Transactional
  public boolean mailCode(PendingRegistration pending) {
    var cid = userActivationRepository.hold(new UserActivationToken(pending.token()));
    if (cid.isEmpty()) return false;
    var now = Instant.now();
    var untilRegistrationEnds = Duration.between(now, pending.expiresAt());
    var code = pending.code().usableFor(now);
    var usableFor = code.compareTo(untilRegistrationEnds) < 0 ? code : untilRegistrationEnds;
    long minutes = Math.max(1, usableFor.plusSeconds(59).toMinutes());
    mailService.sendChallenge(
        new Challenge(Flow.REGISTRATION, cid.get().value()),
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
    return true;
  }

  @Transactional
  public void withdrawCode(PendingRegistration pending) {
    userActivationRepository
        .hold(new UserActivationToken(pending.token()))
        .ifPresent(
            cid -> mailService.cancelChallenge(new Challenge(Flow.REGISTRATION, cid.value())));
  }

  @Transactional
  public void cancel(UserActivationToken token) {
    userActivationRepository.useToken(token).ifPresent(this::withdrawMail);
  }

  private void withdrawMail(Cid cid) {
    mailService.cancelChallenge(new Challenge(Flow.ACTIVATION, cid.value()));
    mailService.cancelChallenge(new Challenge(Flow.REGISTRATION, cid.value()));
  }

  @Transactional
  public Registered register(PendingRegistration pending, NewUserByCode data) {
    if (!pending.emailConfirmed() || !pending.expiresAt().isAfter(Instant.now()))
      throw new UserActivationRepository.TokenNotActivatedRuntimeException();
    Nick nick = new Nick(data.nick);
    FirstName firstName = new FirstName(data.firstName);
    LastName lastName = new LastName(data.lastName);
    AcceptanceYear acceptanceYear = new AcceptanceYear(data.acceptanceYear);
    Language language = Language.valueOf(data.language);
    UnencryptedPassword password =
        data.password == null ? null : new UnencryptedPassword(data.password);

    Cid cid =
        this.userActivationRepository
            .useToken(new UserActivationToken(pending.token()))
            .orElseThrow(UserActivationRepository.TokenNotActivatedRuntimeException::new);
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
      throw new RegistrationConflictException();
    }

    withdrawMail(cid);
    try {
      this.allowListRepository.remove(cid);
    } catch (AllowListRepository.HasActivationCodeException e) {
      throw new IllegalStateException("The cid was activated again while registering", e);
    }

    return new Registered(userId.value(), password != null);
  }

  private void sendEmail(Cid cid, UserActivationToken userActivationToken) {
    String to = cid.value() + "@" + MAIL_POSTFIX;
    String resetUrl = baseUrl + "/register?token=" + userActivationToken.value();
    String message =
        """
        Follow the link to finish up creating your account.
        The link is valid for 15 minutes.
        %s
        """
            .formatted(resetUrl);

    this.mailService.sendChallenge(
        new Challenge(Flow.ACTIVATION, cid.value()),
        to,
        "Gamma activation url",
        message,
        UserActivation.LIFETIME);
  }

  public record NewUserByCode(
      String password,
      String nick,
      String firstName,
      String lastName,
      int acceptanceYear,
      String language) {}

  public record Registered(UUID userId, boolean withPassword) {}

  public static class RegistrationConflictException extends RuntimeException {
    public RegistrationConflictException() {
      super("Please double check your details");
    }
  }
}
