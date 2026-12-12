package it.chalmers.gamma.app.admin.domain;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;

public interface AdminRepository {

  boolean hasAdminOrPendingRecovery();

  boolean isAdmin(UserId userId);

  boolean isUnlockedAdmin(UserId userId);

  void setAdmin(UserId userId, boolean admin);

  List<UserId> getAll();

  void lockAdminChanges();

  long countUsableAdmins();

  long countUsableAdminsOtherThan(UserId userId);
}
