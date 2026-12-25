package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import java.util.List;

public interface GdprTrainedRepository {

  int train(List<UserId> users);

  void untrain(List<UserId> users);

  List<UserId> getAll();

  void lockChanges();

  boolean getGdprTrainedStatus(UserId userId);
}
