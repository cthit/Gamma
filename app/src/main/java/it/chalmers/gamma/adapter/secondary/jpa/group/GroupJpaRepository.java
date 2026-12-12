package it.chalmers.gamma.adapter.secondary.jpa.group;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface GroupJpaRepository extends JpaRepository<GroupEntity, UUID> {
  List<GroupEntity> findAllBySuperGroupId(UUID id);

  @Query(
      "SELECT g FROM GroupEntity g WHERE EXISTS (SELECT 1 FROM MembershipEntity m "
          + "WHERE m.id.group = g AND m.id.user.id = :userId)")
  List<GroupEntity> findAllByMember(@Param("userId") UUID userId);

  Optional<GroupEntity> findByName(String name);

  /**
   * Increases the version of a group, which locks it until the transaction ends.
   *
   * @return 0 when there is no such group
   */
  @Modifying
  @Query("UPDATE GroupEntity g SET g.version = g.version + 1, g.updatedAt = :now WHERE g.id = :id")
  int increaseVersion(@Param("id") UUID id, @Param("now") Instant now);

  /** The version of a group as stored now. Empty when there is none. */
  @Query("SELECT g.version FROM GroupEntity g WHERE g.id = :id")
  Optional<Integer> findVersion(@Param("id") UUID id);

  /**
   * The version of a group, which locks it until the transaction ends. Empty when there is none.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  @Query(
      value = "SELECT version FROM g_group WHERE group_id = :id FOR NO KEY UPDATE",
      nativeQuery = true)
  Optional<Integer> lockVersion(@Param("id") UUID id);
}
