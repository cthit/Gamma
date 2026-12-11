package it.chalmers.gamma.adapter.secondary.jpa.group;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroupImagesJpaRepository extends JpaRepository<GroupImagesEntity, UUID> {}
