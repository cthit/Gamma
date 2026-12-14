package it.chalmers.gamma.app.admin;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminFacade {

  private final AccessGuard accessGuard;
  private final AdminRepository adminRepository;
  private final RecoveryKeyRepository recoveryKeys;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard usableAdminGuard;

  public AdminFacade(
      AccessGuard accessGuard,
      AdminRepository adminRepository,
      RecoveryKeyRepository recoveryKeys,
      RecentSignIn recentSignIn,
      UsableAdminGuard usableAdminGuard) {
    this.accessGuard = accessGuard;
    this.adminRepository = adminRepository;
    this.recoveryKeys = recoveryKeys;
    this.recentSignIn = recentSignIn;
    this.usableAdminGuard = usableAdminGuard;
  }

  @Transactional
  public void setAdmins(Collection<UUID> loaded, Collection<UUID> admins) {
    accessGuard.require(isAdmin());
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lockAsAdmin();

    if (!this.recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }

    if (admins.isEmpty()) {
      throw new IllegalArgumentException("There must be at least one admin");
    }

    Set<UUID> before =
        this.adminRepository.getAll().stream().map(UserId::value).collect(Collectors.toSet());
    if (!before.equals(Set.copyOf(loaded))) {
      throw new StaleDomainObjectException();
    }
    Set<UUID> after = Set.copyOf(admins);

    for (UUID userId : after) {
      if (!before.contains(userId)) {
        var id = new UserId(userId);
        this.adminRepository.setAdmin(id, true);
        recoveryKeys.delete(id);
      }
    }

    for (UUID userId : before) {
      if (!after.contains(userId)) {
        this.adminRepository.setAdmin(new UserId(userId), false);
      }
    }
    usableAdmin.assertUsableAdminRemains();
  }

  public List<UUID> getAllAdmins() {
    accessGuard.require(isAdmin());

    return this.adminRepository.getAll().stream().map(UserId::value).toList();
  }
}
