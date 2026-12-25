package it.chalmers.gamma.accounts;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryKeyRepository;
import it.chalmers.gamma.signin.UsableAdminGuard;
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
