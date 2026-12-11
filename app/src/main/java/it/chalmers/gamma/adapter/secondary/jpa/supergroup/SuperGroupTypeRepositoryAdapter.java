package it.chalmers.gamma.adapter.secondary.jpa.supergroup;

import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupTypeRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupTypeRepository.SuperGroupTypeUsage;
import jakarta.transaction.Transactional;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class SuperGroupTypeRepositoryAdapter implements SuperGroupTypeRepository {

  private static final PersistenceErrorState typeIsUsed =
      new PersistenceErrorState(
          "g_super_group_super_group_type_name_fkey",
          PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private final SuperGroupTypeJpaRepository repository;

  public SuperGroupTypeRepositoryAdapter(SuperGroupTypeJpaRepository repository) {
    this.repository = repository;
  }

  @Transactional
  @Override
  public void add(SuperGroupType superGroupType) throws SuperGroupTypeAlreadyExistsException {
    if (this.repository.existsById(superGroupType.value())) {
      throw new SuperGroupTypeAlreadyExistsException(superGroupType.value());
    }

    this.repository.saveAndFlush(new SuperGroupTypeEntity(superGroupType));
  }

  @Override
  @Transactional(rollbackOn = SuperGroupTypeHasUsagesException.class)
  public void delete(SuperGroupType superGroupType)
      throws SuperGroupTypeNotFoundException, SuperGroupTypeHasUsagesException {
    String type = superGroupType.value();
    if (!this.repository.existsById(type)) {
      throw new SuperGroupTypeNotFoundException();
    }
    if (this.repository.countSuperGroups(type) > 0) {
      throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.SUPER_GROUPS);
    }
    if (this.repository.countApiKeySettings(type) > 0) {
      throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.API_KEYS);
    }
    try {
      this.repository.deleteById(type);
      // Now, so that a use added meanwhile fails the delete here rather than at commit.
      this.repository.flush();
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);
      if (state.equals(typeIsUsed)) {
        throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.SUPER_GROUPS);
      } else if (state.type() == PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION) {
        // Every other table that refers to a type holds settings of API keys.
        throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.API_KEYS);
      }
      throw e;
    }
  }

  @Override
  public List<SuperGroupType> getAll() {
    return this.repository.findAll().stream()
        .map(SuperGroupTypeEntity::getId)
        .map(SuperGroupType::new)
        .toList();
  }
}
