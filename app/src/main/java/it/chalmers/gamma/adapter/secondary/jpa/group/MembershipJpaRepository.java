package it.chalmers.gamma.adapter.secondary.jpa.group;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MembershipJpaRepository extends JpaRepository<MembershipEntity, MembershipPK> {
  List<MembershipEntity> findAllById_Post_Id(UUID postId);

  boolean existsById_Post_Id(UUID postId);

  List<MembershipEntity> findAllById_User_Id(UUID userId);

  @Query(
      "SELECT DISTINCT g.members "
          + "FROM GroupEntity g "
          + "WHERE g.superGroup.id = :superGroupId")
  List<MembershipEntity> findAllBySuperGroup(@Param("superGroupId") UUID superGroupId);

  /**
   * Sets the unofficial post name of a membership, if it is still {@code from}: empty for none.
   *
   * @return 0 when there is no such membership or its name is no longer {@code from}
   */
  @Modifying
  @Query(
      "UPDATE MembershipEntity m SET m.unofficialPostName = :name "
          + "WHERE m.id.group.id = :groupId AND m.id.post.id = :postId AND m.id.user.id = :userId"
          + " AND COALESCE(m.unofficialPostName, '') = :from")
  int updateUnofficialPostName(
      @Param("groupId") UUID groupId,
      @Param("postId") UUID postId,
      @Param("userId") UUID userId,
      @Param("from") String from,
      @Param("name") String name);

  @Query(
      "SELECT COUNT(m) > 0 FROM MembershipEntity m "
          + "WHERE m.id.group.id = :groupId AND m.id.post.id = :postId AND m.id.user.id = :userId")
  boolean isMember(
      @Param("groupId") UUID groupId, @Param("postId") UUID postId, @Param("userId") UUID userId);
}
