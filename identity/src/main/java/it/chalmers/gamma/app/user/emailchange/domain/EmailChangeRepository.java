package it.chalmers.gamma.app.user.emailchange.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Duration;
import java.util.Optional;

public interface EmailChangeRepository {

  Duration VALIDITY = Duration.ofHours(1);

  record EmailChange(UserId userId, Email newEmail) {}

  EmailChangeToken create(UserId userId, Email newEmail);

  Optional<EmailChange> get(EmailChangeToken token, UserId userId);

  Optional<EmailChange> use(EmailChangeToken token, UserId userId);

  void delete(UserId userId);

  int removeExpired();
}
