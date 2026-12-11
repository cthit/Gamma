package it.chalmers.gamma.adapter.secondary.jpa.supergroup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface SuperGroupJpaRepository extends JpaRepository<SuperGroupEntity, UUID> {
  List<SuperGroupEntity> findAllBySuperGroupType_Name(String type);

  /**
   * Makes deleting super groups wait for any other deletion of one to end, so that two super groups
   * that a client is restricted to can't both be deleted at once, each seeing the other still
   * there.
   */
  @Query(value = "SELECT CAST(pg_advisory_xact_lock(7102466) AS VARCHAR)", nativeQuery = true)
  String lockDeletions();

  /**
   * Locks a super group until the transaction ends. Nothing can start using it meanwhile: rows that
   * refer to it wait for the lock.
   */
  @Query(
      value =
          "SELECT CAST(super_group_id AS VARCHAR) FROM g_super_group"
              + " WHERE super_group_id = :id FOR UPDATE",
      nativeQuery = true)
  Optional<String> lockForUpdate(@Param("id") UUID id);

  /**
   * The version of a super group, which locks it until the transaction ends. Empty when there is
   * none.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  @Query(
      value = "SELECT version FROM g_super_group WHERE super_group_id = :id FOR NO KEY UPDATE",
      nativeQuery = true)
  Optional<Integer> lockVersion(@Param("id") UUID id);

  @Query(value = "SELECT COUNT(*) FROM g_group WHERE super_group_id = :id", nativeQuery = true)
  long countGroups(@Param("id") UUID id);

  /** The client authorities given to the members of a super group. */
  @Query(
      value = "SELECT COUNT(*) FROM g_client_authority_super_group WHERE super_group_id = :id",
      nativeQuery = true)
  long countClientAuthorities(@Param("id") UUID id);

  /**
   * The clients that only the members of this super group may sign in to. A client whose
   * restriction names no super group lets everyone sign in.
   */
  @Query(
      value =
          """
          SELECT COUNT(*) FROM g_client_restriction_super_group r
          WHERE r.super_group_id = :id
            AND NOT EXISTS (
                SELECT 1 FROM g_client_restriction_super_group other
                WHERE other.restriction_id = r.restriction_id AND other.super_group_id <> :id)
          """,
      nativeQuery = true)
  long countClientsOnlyRestrictedTo(@Param("id") UUID id);
}
