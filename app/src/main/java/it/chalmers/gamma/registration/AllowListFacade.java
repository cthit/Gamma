package it.chalmers.gamma.registration;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;
import static it.chalmers.gamma.access.AccessGuard.isApi;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.people.AccountLookup;
import it.chalmers.gamma.people.Cid;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AllowListFacade {

  private final AccessGuard accessGuard;
  private final AllowListRepository allowListRepository;
  private final AccountLookup accounts;

  public AllowListFacade(
      AccessGuard accessGuard, AllowListRepository allowListRepository, AccountLookup accounts) {
    this.accessGuard = accessGuard;
    this.allowListRepository = allowListRepository;
    this.accounts = accounts;
  }

  public List<String> getAllowList() {
    this.accessGuard.require(isAdmin());

    return this.allowListRepository.getAllowList().stream().map(Cid::value).toList();
  }

  public void allow(String cidRaw)
      throws AllowListRepository.AlreadyAllowedException, AlreadyAUserException {
    Cid cid = new Cid(cidRaw);

    this.accessGuard.requireEither(isAdmin(), isApi(ApiKeyType.ALLOW_LIST));

    if (this.accounts.findId(cid).isPresent()) {
      throw new AlreadyAUserException();
    }

    this.allowListRepository.allow(cid);
  }

  public void removeFromAllowList(String cid)
      throws AllowListRepository.NotOnAllowListException,
          AllowListRepository.HasActivationCodeException {
    this.accessGuard.requireEither(isAdmin(), isApi(ApiKeyType.ALLOW_LIST));

    this.allowListRepository.remove(new Cid(cid));
  }

  public boolean isAllowed(String cid) {
    this.accessGuard.requireEither(isAdmin(), isApi(ApiKeyType.ALLOW_LIST));

    return this.allowListRepository.isAllowed(new Cid(cid));
  }

  public static final class AlreadyAUserException extends Exception {
    public AlreadyAUserException() {
      super("Cid is already a user");
    }
  }
}
