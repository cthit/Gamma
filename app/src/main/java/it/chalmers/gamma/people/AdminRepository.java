package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import java.util.List;

public interface AdminRepository {

  boolean hasAdminOrPendingRecovery();

  boolean isAdmin(UserId userId);

  boolean lockActiveAdmin(UserId userId);

  void setAdmin(UserId userId, boolean admin);

  List<UserId> getAll();

  void lockAdminChanges();

  long countUsableAdmins();

  long countUsableAdminsOtherThan(UserId userId);
}
