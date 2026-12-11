package it.chalmers.gamma.adapter.secondary.jpa.group;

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
public interface PostJpaRepository extends JpaRepository<PostEntity, UUID> {
  List<PostEntity> findAllByOrderByOrderAsc();

  /** The version of a post, which locks it until the transaction ends. Empty when there is none. */
  @Transactional(propagation = Propagation.MANDATORY)
  @Query(
      value = "SELECT version FROM g_post WHERE post_id = :id FOR NO KEY UPDATE",
      nativeQuery = true)
  Optional<Integer> lockVersion(@Param("id") UUID id);
}
