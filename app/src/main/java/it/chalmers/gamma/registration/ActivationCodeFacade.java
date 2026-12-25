package it.chalmers.gamma.registration;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.Cid;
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
