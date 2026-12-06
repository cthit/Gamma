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

  List<MembershipEntity> findAllById_User_Id(UUID userId);

  @Query(
      "SELECT DISTINCT g.members "
          + "FROM GroupEntity g "
          + "WHERE g.superGroup.id = :superGroupId")
  List<MembershipEntity> findAllBySuperGroup(@Param("superGroupId") UUID superGroupId);

  @Modifying
  @Query(
      "UPDATE MembershipEntity m SET m.unofficialPostName = :name "
          + "WHERE m.id.group.id = :groupId AND m.id.post.id = :postId AND m.id.user.id = :userId")
  int updateUnofficialPostName(
      @Param("groupId") UUID groupId,
      @Param("postId") UUID postId,
      @Param("userId") UUID userId,
      @Param("name") String name);
}
