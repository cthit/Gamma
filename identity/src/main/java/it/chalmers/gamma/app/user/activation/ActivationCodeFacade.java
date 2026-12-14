package it.chalmers.gamma.app.user.activation;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.user.activation.domain.UserActivation;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivationCodeFacade {

  private final MailService mail;
  private final AccessGuard accessGuard;
  private final UserActivationRepository userActivationRepository;

  public ActivationCodeFacade(
      AccessGuard accessGuard,
      UserActivationRepository userActivationRepository,
      MailService mail) {
    this.mail = mail;
    this.accessGuard = accessGuard;
    this.userActivationRepository = userActivationRepository;
  }

  public List<UserActivationDTO> getAllUserActivations() {
    this.accessGuard.require(isAdmin());

    return this.userActivationRepository.getAll().stream().map(UserActivationDTO::new).toList();
  }

  @Transactional
  public void removeUserActivation(String cid) {
    this.accessGuard.require(isAdmin());

    var account = new Cid(cid);
    userActivationRepository.removeActivation(account);
    mail.cancelChallenge(new Challenge(Flow.ACTIVATION, account.value()));
    mail.cancelChallenge(new Challenge(Flow.REGISTRATION, account.value()));
  }

  public record UserActivationDTO(String cid, Instant createdAt) {
    public UserActivationDTO(UserActivation userActivation) {
      this(userActivation.cid().value(), userActivation.createdAt());
    }
  }
}
