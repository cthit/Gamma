package it.chalmers.gamma.adapter.secondary.jpa.user.gdpr;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface GdprTrainedJpaRepository extends JpaRepository<GdprTrainedEntity, UUID> {

  @Query(value = "SELECT CAST(pg_advisory_xact_lock(7102464) AS VARCHAR)", nativeQuery = true)
  String lockChanges();
}
