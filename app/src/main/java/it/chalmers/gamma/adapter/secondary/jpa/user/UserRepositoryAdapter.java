package it.chalmers.gamma.adapter.secondary.jpa.user;

import it.chalmers.gamma.adapter.secondary.jpa.client.ClientJpaRepository;
import it.chalmers.gamma.adapter.secondary.jpa.util.MutableEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.oauth2.domain.GammaAuthorizationRepository;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.security.SessionRevocationService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserRepositoryAdapter implements UserRepository {

  private final UserJpaRepository repository;
  private final UserEntityConverter converter;
  private final UserAvatarJpaRepository userAvatarJpaRepository;
  private final PasswordEncoder passwordEncoder;
  private final EntityManager entityManager;
  private final ClientJpaRepository ownedClients;
  private final GammaAuthorizationRepository authorizations;
  private final SessionRevocationService sessions;

  private final PersistenceErrorState cidNotUnique =
      new PersistenceErrorState("g_user_cid_key", PersistenceErrorState.Type.NOT_UNIQUE);

  private final PersistenceErrorState emailNotUnique =
      new PersistenceErrorState("g_user_email_key", PersistenceErrorState.Type.NOT_UNIQUE);

  public UserRepositoryAdapter(
      UserJpaRepository repository,
      UserEntityConverter converter,
      UserAvatarJpaRepository userAvatarJpaRepository,
      PasswordEncoder passwordEncoder,
      EntityManager entityManager,
      ClientJpaRepository ownedClients,
      GammaAuthorizationRepository authorizations,
      SessionRevocationService sessions) {
    this.repository = repository;
    this.converter = converter;
    this.userAvatarJpaRepository = userAvatarJpaRepository;
    this.passwordEncoder = passwordEncoder;
    this.entityManager = entityManager;
    this.ownedClients = ownedClients;
    this.authorizations = authorizations;
    this.sessions = sessions;
  }

  @Override
  public void create(GammaUser user, UnencryptedPassword password)
      throws CidAlreadyInUseException, EmailAlreadyInUseException {
    try {
      this.save(toEntity(user, password != null ? password.value() : null));
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);

      if (cidNotUnique.equals(state)) {
        throw new CidAlreadyInUseException();
      } else if (emailNotUnique.equals(state)) {
        throw new EmailAlreadyInUseException();
      }

      throw e;
    }
  }

  @Override
  @Transactional
  public void save(GammaUser user) {
    // Locked before the version is checked, so that nothing can change the user between the check
    // and the write, which writes every column: a new email confirmed meanwhile would otherwise be
    // undone unseen. Users are created with create(), so a user who is gone was deleted meanwhile,
    // and is not created again.
    MutableEntity.requireExistingVersion(
        this.repository.lockVersion(user.id().value()), user.extended().version());
    this.save(toEntity(user, null));
  }

  private void save(UserEntity userEntity) {
    this.repository.saveAndFlush(userEntity);
  }

  @Override
  @Transactional
  public void delete(UserId userId) {
    lockForUpdate(userId);
    var clients =
        this.ownedClients.findAllByCreatedBy(userId.value()).stream()
            .map(client -> client.getId().toString())
            .toList();
    this.repository.deleteById(userId.value());
    this.repository.flush();
    // Flush first: client-row locks wait for any in-flight issuance to finish. A later
    // issuance cannot find the deleted user/client, and all earlier grants are now visible.
    this.authorizations.revokeForUser(userId.value().toString(), null);
    clients.forEach(this.authorizations::revokeForClient);
    this.sessions.revokeAll(userId);
  }

  @Override
  public boolean isActive(UserId userId) {
    return this.repository.findLockedById(userId.value()).map(locked -> !locked).orElse(false);
  }

  @Override
  public void lockForUpdate(UserId userId) {
    this.repository.lockForUpdate(userId.value());
  }

  @Override
  public List<GammaUser> getAll() {
    return this.repository.findAll().stream()
        .map(this.converter::toDomain)
        .filter(Objects::nonNull)
        .toList();
  }

  @Override
  public Optional<GammaUser> get(UserId userId) {
    return this.repository.findById(userId.getValue()).map(this.converter::toDomain);
  }

  @Override
  public Optional<GammaUser> get(Cid cid) {
    return this.repository.findByCid(cid.getValue()).map(this.converter::toDomain);
  }

  @Override
  public Optional<GammaUser> get(Email email) {
    return this.repository.findByEmailIgnoreCase(email.value()).map(this.converter::toDomain);
  }

  @Override
  public Optional<UserId> findId(Cid cid) {
    return this.repository.findByCidIgnoreCase(cid.getValue()).map(user -> new UserId(user.id));
  }

  @Override
  public Optional<UserId> findId(Email email) {
    return this.repository.findByEmailIgnoreCase(email.value()).map(user -> new UserId(user.id));
  }

  @Override
  public boolean checkPassword(UserId userId, UnencryptedPassword password)
      throws UserNotFoundException {
    UserEntity entity =
        this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new);
    if (entity.password == null) {
      return false;
    }
    return passwordEncoder.matches(password.value(), entity.password);
  }

  @Override
  public void setPassword(UserId userId, UnencryptedPassword newPassword)
      throws UserNotFoundException {
    if (this.repository.updatePassword(
            userId.value(), passwordEncoder.encode(newPassword.value()), Instant.now())
        == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public boolean hasPassword(UserId userId) throws UserNotFoundException {
    UserEntity userEntity =
        this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new);
    return userEntity.password != null;
  }

  @Override
  public void removePassword(UserId userId) throws UserNotFoundException {
    if (this.repository.updatePassword(userId.value(), null, Instant.now()) == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public void lockSignInMethods(UserId userId) throws UserNotFoundException {
    UserEntity entity =
        this.repository.lockById(userId.value()).orElseThrow(UserNotFoundException::new);
    // The user may have been read before waiting for this lock. Reload the managed snapshot
    // so checks made after acquiring it see the transaction that released the lock. Detach
    // also removes its cascading avatar graph; Hibernate's refresh path crashes on that
    // bidirectional association. The database row lock remains held until transaction end.
    this.entityManager.detach(entity);
    this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new);
  }

  @Override
  public boolean isLocked(UserId userId) throws UserNotFoundException {
    return this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new).locked;
  }

  @Override
  public Optional<Instant> sessionsRevokedAt(UserId userId) throws UserNotFoundException {
    return Optional.ofNullable(
        this.repository
            .findById(userId.value())
            .orElseThrow(UserNotFoundException::new)
            .sessionsRevokedAt);
  }

  @Override
  public void revokeSessions(UserId userId) throws UserNotFoundException {
    if (this.repository.revokeSessions(userId.value(), Instant.now().truncatedTo(ChronoUnit.MICROS))
        == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public boolean isEmailRecoveryEnabled(UserId userId) throws UserNotFoundException {
    UserEntity userEntity =
        this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new);
    return userEntity.emailRecovery && !userEntity.emailRecoveryRequiresVerification;
  }

  @Override
  public void setEmailRecoveryEnabled(UserId userId, boolean enabled) throws UserNotFoundException {
    if (this.repository.updateEmailRecovery(userId.value(), enabled, Instant.now()) == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public boolean emailRecoveryRequiresVerification(UserId userId) {
    return this.repository
        .findById(userId.value())
        .orElseThrow(UserNotFoundException::new)
        .emailRecoveryRequiresVerification;
  }

  @Override
  public void requireEmailRecoveryVerification(UserId userId) {
    if (this.repository.updateRecoveryEmailVerification(userId.value(), true, Instant.now()) == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public void confirmRecoveryEmail(UserId userId) {
    if (this.repository.updateRecoveryEmailVerification(userId.value(), false, Instant.now())
        == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public void setEmail(UserId userId, Email currentEmail, Email newEmail)
      throws UserNotFoundException, EmailAlreadyInUseException, EmailChangedException {
    // The version is advanced so that a save based on a snapshot from before this change is
    // rejected as stale, instead of silently restoring the old email.
    int updated;
    try {
      updated =
          this.repository.updateEmail(
              userId.value(), currentEmail.value(), newEmail.value(), Instant.now());
    } catch (DataIntegrityViolationException e) {
      if (emailNotUnique.equals(PersistenceErrorHelper.getState(e))) {
        throw new EmailAlreadyInUseException();
      }

      throw e;
    }

    if (updated == 0) {
      if (!this.repository.existsById(userId.value())) {
        throw new UserNotFoundException();
      }

      throw new EmailChangedException();
    }
  }

  @Override
  public void setLocked(UserId userId, boolean locked) throws UserNotFoundException {
    // Only touches the lock, so it can't overwrite a concurrent change. Because the version goes
    // up, a save based on a snapshot from before this change is rejected as stale instead of
    // silently undoing it. Truncated to what the column stores, so that the revocation time read
    // back is the same as the one used here.
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    int updated =
        locked
            ? this.repository.lock(userId.value(), now)
            : this.repository.unlock(userId.value(), now);

    if (updated == 0) {
      throw new UserNotFoundException();
    }
  }

  @Override
  public void acceptUserAgreement(UserId userId) {
    UserEntity userEntity =
        this.repository.findById(userId.value()).orElseThrow(UserNotFoundException::new);
    userEntity.acceptUserAgreement();
    save(userEntity);
  }

  private UserEntity toEntity(GammaUser d, String password) {
    UserEntity e = this.repository.findById(d.id().value()).orElse(new UserEntity());
    UserExtended extended = d.extended();

    e.increaseVersion(extended.version());

    if (e.userAgreementAccepted == null) {
      e.userAgreementAccepted = Instant.now();
    }

    e.id = d.id().value();
    e.cid = d.cid().value();
    e.acceptanceYear = d.acceptanceYear().value();
    e.email = extended.email().value();
    e.firstName = d.firstName().value();
    e.lastName = d.lastName().value();
    e.nick = d.nick().value();
    // Only used when the user is created, see UserEntity.locked
    e.locked = d.extended().locked();
    e.language = d.language();

    if (password != null) {
      e.password = passwordEncoder.encode(password);
    }

    if (d.extended().avatarUri() != null) {
      e.userAvatar =
          this.userAvatarJpaRepository.findById(d.id().value()).orElse(new UserAvatarEntity());
      e.userAvatar.userId = e.id;
      e.userAvatar.user = e;
      e.userAvatar.avatarUri = d.extended().avatarUri().value();
    } else if (e.userAvatar != null) {
      this.userAvatarJpaRepository.delete(e.userAvatar);
      e.userAvatar = null;
    }

    return e;
  }
}
