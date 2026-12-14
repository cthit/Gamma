package it.chalmers.gamma.app.user.gdpr;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;

public interface GdprTrainedRepository {

  int train(List<UserId> users);

  void untrain(List<UserId> users);

  List<UserId> getAll();

  void lockChanges();

  boolean getGdprTrainedStatus(UserId userId);
}
