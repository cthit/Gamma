package it.chalmers.gamma.adapter.secondary.jpa.supergroup;

import it.chalmers.gamma.adapter.secondary.jpa.text.TextEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.MutableEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository.SuperGroupUsage;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class SuperGroupRepositoryAdapter implements SuperGroupRepository {

  private static final PersistenceErrorState typeNotFound =
      new PersistenceErrorState(
          "g_super_group_super_group_type_name_fkey",
          PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private static final PersistenceErrorState nameAlreadyExists =
      new PersistenceErrorState("g_super_group_e_name_key", PersistenceErrorState.Type.NOT_UNIQUE);
  private static final PersistenceErrorState hasGroups =
      new PersistenceErrorState(
          "g_group_super_group_id_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private static final PersistenceErrorState givesClientAuthorities =
      new PersistenceErrorState(
          "g_client_authority_super_group_super_group_id_fkey",
          PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private final SuperGroupJpaRepository repository;
  private final SuperGroupTypeJpaRepository superGroupTypeJpaRepository;
  private final SuperGroupEntityConverter superGroupEntityConverter;

  public SuperGroupRepositoryAdapter(
      SuperGroupJpaRepository repository,
      SuperGroupTypeJpaRepository superGroupTypeJpaRepository,
      SuperGroupEntityConverter superGroupEntityConverter) {
    this.repository = repository;
    this.superGroupTypeJpaRepository = superGroupTypeJpaRepository;
    this.superGroupEntityConverter = superGroupEntityConverter;
  }

  @Override
  @Transactional
  public void save(SuperGroup superGroup) {
    try {
      this.repository.saveAndFlush(toEntity(superGroup));
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);

      if (state.equals(typeNotFound)) {
        throw new TypeNotFoundRuntimeException();
      } else if (state.equals(nameAlreadyExists)) {
        throw new NameAlreadyExistsRuntimeException();
      }

      throw e;
    }
  }

  @Override
  @Transactional(rollbackOn = SuperGroupIsUsedException.class)
  public void delete(SuperGroupId superGroupId)
      throws SuperGroupNotFoundException, SuperGroupIsUsedException {
    UUID id = superGroupId.value();
    // Locked before looking at what uses it, so that nothing can start using it before it is gone.
    // The database deletes it from the restrictions of clients by itself, and a client that was
    // left restricted to no super group, by a client created meanwhile or by deleting another
    // super group at the same time, would let everyone sign in.
    this.repository.lockDeletions();
    if (this.repository.lockForUpdate(id).isEmpty()) {
      throw new SuperGroupNotFoundException();
    }
    if (this.repository.countGroups(id) > 0) {
      throw new SuperGroupIsUsedException(SuperGroupUsage.GROUPS);
    }
    if (this.repository.countClientAuthorities(id) > 0) {
      throw new SuperGroupIsUsedException(SuperGroupUsage.CLIENT_AUTHORITIES);
    }
    if (this.repository.countClientsOnlyRestrictedTo(id) > 0) {
      throw new SuperGroupIsUsedException(SuperGroupUsage.ONLY_CLIENT_RESTRICTION);
    }
    try {
      this.repository.deleteById(id);
      this.repository.flush();
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);
      if (state.equals(hasGroups)) {
        throw new SuperGroupIsUsedException(SuperGroupUsage.GROUPS);
      } else if (state.equals(givesClientAuthorities)) {
        throw new SuperGroupIsUsedException(SuperGroupUsage.CLIENT_AUTHORITIES);
      }
      throw e;
    }
  }

  @Override
  public List<SuperGroup> getAll() {
    return this.repository.findAll().stream()
        .map(this.superGroupEntityConverter::toDomain)
        .toList();
  }

  @Override
  public List<SuperGroup> getAllByType(SuperGroupType superGroupType) {
    boolean typeExists = this.superGroupTypeJpaRepository.existsById(superGroupType.value());
    if (!typeExists) {
      throw new TypeNotFoundRuntimeException();
    }

    return this.repository.findAllBySuperGroupType_Name(superGroupType.value()).stream()
        .map(this.superGroupEntityConverter::toDomain)
        .toList();
  }

  @Override
  public Optional<SuperGroup> get(SuperGroupId superGroupId) {
    return this.repository
        .findById(superGroupId.value())
        .map(this.superGroupEntityConverter::toDomain);
  }

  private SuperGroupEntity toEntity(SuperGroup superGroup) {
    // Locked before the version is checked, so that nothing can change the super group between the
    // check and the write.
    MutableEntity.requireVersion(
        this.repository.lockVersion(superGroup.id().value()), superGroup.version());
    SuperGroupEntity superGroupEntity =
        this.repository.findById(superGroup.id().value()).orElse(new SuperGroupEntity());

    superGroupEntity.increaseVersion(superGroup.version());

    superGroupEntity.id = superGroup.id().value();
    superGroupEntity.superGroupType =
        this.superGroupTypeJpaRepository.getById(superGroup.type().value());
    superGroupEntity.name = superGroup.name().value();
    superGroupEntity.prettyName = superGroup.prettyName().value();

    if (superGroupEntity.description == null) {
      superGroupEntity.description = new TextEntity();
    }

    superGroupEntity.description.apply(superGroup.description());

    return superGroupEntity;
  }
}
