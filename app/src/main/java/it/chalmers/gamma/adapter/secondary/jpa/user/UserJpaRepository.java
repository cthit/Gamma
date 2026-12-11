package it.chalmers.gamma.adapter.secondary.jpa.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface UserJpaRepository extends JpaRepository<UserEntity, UUID> {

  Optional<UserEntity> findByCid(String cid);

  Optional<UserEntity> findByCidIgnoreCase(String cid);

  Optional<UserEntity> findByEmailIgnoreCase(String email);

  @Query(
      value = "SELECT CAST(user_id AS VARCHAR) FROM g_user WHERE user_id = :id FOR UPDATE",
      nativeQuery = true)
  Optional<String> lockForUpdate(@Param("id") UUID id);

  /** The version of a user, which locks it until the transaction ends. Empty when there is none. */
  @Transactional(propagation = Propagation.MANDATORY)
  @Query(
      value = "SELECT version FROM g_user WHERE user_id = :id FOR NO KEY UPDATE",
      nativeQuery = true)
  Optional<Integer> lockVersion(@Param("id") UUID id);

  @Query("SELECT u.locked FROM UserEntity u WHERE u.id = :id")
  Optional<Boolean> findLockedById(@Param("id") UUID id);

  @Query("SELECT u.email FROM UserEntity u WHERE u.id = :id")
  Optional<String> findEmailById(@Param("id") UUID id);

  /**
   * Only touches the email and the version, so it can't overwrite a concurrent change to any other
   * column, such as the password. Only changes the email if it is still the current email.
   */
  @Transactional
  @Modifying
  @Query(
      "update UserEntity u set u.email = :email, u.version = u.version + 1, u.updatedAt = :now"
          + " where u.id = :id and u.email = :currentEmail")
  int updateEmail(
      @Param("id") UUID id,
      @Param("currentEmail") String currentEmail,
      @Param("email") String email,
      @Param("now") Instant now);

  @Transactional
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update UserEntity u set u.password = :password, u.version = u.version + 1,"
          + " u.updatedAt = :now where u.id = :id")
  int updatePassword(
      @Param("id") UUID id, @Param("password") String password, @Param("now") Instant now);

  @Transactional
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update UserEntity u set u.emailRecovery = :enabled, u.version = u.version + 1,"
          + " u.updatedAt = :now where u.id = :id")
  int updateEmailRecovery(
      @Param("id") UUID id, @Param("enabled") boolean enabled, @Param("now") Instant now);

  @Transactional
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update UserEntity u set u.emailRecoveryRequiresVerification = :required,"
          + " u.version = u.version + 1, u.updatedAt = :now where u.id = :id")
  int updateRecoveryEmailVerification(
      @Param("id") UUID id, @Param("required") boolean required, @Param("now") Instant now);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from UserEntity u where u.id = :id")
  Optional<UserEntity> lockById(@Param("id") UUID id);

  /**
   * Locks the user and revokes every session that signed in before now. The revocation time never
   * moves backwards, so a lock that commits after a later one can't make sessions valid again.
   */
  @Transactional
  @Modifying
  @Query(
      "update UserEntity u set u.locked = true,"
          + " u.sessionsRevokedAt = case when u.sessionsRevokedAt is null"
          + " or u.sessionsRevokedAt < :now then :now else u.sessionsRevokedAt end,"
          + " u.version = u.version + 1, u.updatedAt = :now where u.id = :id")
  int lock(@Param("id") UUID id, @Param("now") Instant now);

  @Transactional
  @Modifying
  @Query(
      "update UserEntity u set u.locked = false, u.version = u.version + 1, u.updatedAt = :now"
          + " where u.id = :id")
  int unlock(@Param("id") UUID id, @Param("now") Instant now);

  @Transactional
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update UserEntity u set"
          + " u.sessionsRevokedAt = case when u.sessionsRevokedAt is null"
          + " or u.sessionsRevokedAt < :now then :now else u.sessionsRevokedAt end,"
          + " u.version = u.version + 1, u.updatedAt = :now where u.id = :id")
  int revokeSessions(@Param("id") UUID id, @Param("now") Instant now);
}
