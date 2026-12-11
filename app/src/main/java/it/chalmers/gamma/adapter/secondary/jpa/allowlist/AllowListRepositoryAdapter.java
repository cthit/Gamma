package it.chalmers.gamma.adapter.secondary.jpa.allowlist;

import it.chalmers.gamma.adapter.secondary.jpa.user.UserActivationJpaRepository;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import jakarta.transaction.Transactional;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class AllowListRepositoryAdapter implements AllowListRepository {

  private final AllowListJpaRepository allowListJpaRepository;
  private final UserActivationJpaRepository userActivationJpaRepository;

  private final PersistenceErrorState CID_ALREADY_ALLOWED =
      new PersistenceErrorState("g_allow_list_pkey", PersistenceErrorState.Type.NOT_UNIQUE);
  private static final PersistenceErrorState HAS_ACTIVATION_CODE =
      new PersistenceErrorState(
          "g_user_activation_cid_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);

  public AllowListRepositoryAdapter(
      AllowListJpaRepository allowListJpaRepository,
      UserActivationJpaRepository userActivationJpaRepository) {
    this.allowListJpaRepository = allowListJpaRepository;
    this.userActivationJpaRepository = userActivationJpaRepository;
  }

  @Override
  public void allow(Cid cid) throws AlreadyAllowedException {
    try {
      this.allowListJpaRepository.save(new AllowListEntity(cid.value()));
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);

      if (CID_ALREADY_ALLOWED.equals(state)) {
        throw new AlreadyAllowedException();
      }
    }
  }

  @Override
  @Transactional(rollbackOn = HasActivationCodeException.class)
  public void remove(Cid cid) throws NotOnAllowListException, HasActivationCodeException {
    if (this.userActivationJpaRepository.existsById(cid.value())) {
      throw new HasActivationCodeException();
    }
    try {
      this.allowListJpaRepository.deleteById(cid.value());
      // Now, so that a cid activated meanwhile fails the delete here rather than at commit.
      this.allowListJpaRepository.flush();
    } catch (DataIntegrityViolationException e) {
      if (HAS_ACTIVATION_CODE.equals(PersistenceErrorHelper.getState(e))) {
        throw new HasActivationCodeException();
      }
      throw e;
    }
  }

  @Override
  public boolean isAllowed(Cid cid) {
    return this.allowListJpaRepository.existsById(cid.value());
  }

  @Override
  public List<Cid> getAllowList() {
    return this.allowListJpaRepository.findAll().stream()
        .map(AllowListEntity::getId)
        .map(Cid::new)
        .toList();
  }
}
