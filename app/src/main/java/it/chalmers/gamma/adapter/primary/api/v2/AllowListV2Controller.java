package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.allowlist.AllowListFacade;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v2/allowlist")
public class AllowListV2Controller {
  private static final Logger LOGGER = LoggerFactory.getLogger(AllowListV2Controller.class);

  private final AccessGuard accessGuard;
  private final AllowListFacade allowListFacade;

  public AllowListV2Controller(AccessGuard accessGuard, AllowListFacade allowListFacade) {
    this.accessGuard = accessGuard;
    this.allowListFacade = allowListFacade;
  }

  @PostMapping
  public AllowListResult addAllowedUsers(@RequestBody AddAllowListRequest request) {
    accessGuard.requireScope(ApiKeyScope.ALLOWLIST_WRITE);

    if (request == null || request.cids() == null || request.cids().isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cids must not be empty");
    }

    List<String> added = new ArrayList<>();
    List<AllowListFailure> failed = new ArrayList<>();

    for (String cid : request.cids()) {
      try {
        allowListFacade.allow(cid);
        added.add(cid);
        LOGGER.info("Added user {} to allow list", cid);
      } catch (AllowListRepository.AlreadyAllowedException e) {
        failed.add(new AllowListFailure(cid, "ALREADY_ALLOWED"));
      } catch (AllowListFacade.AlreadyAUserException e) {
        failed.add(new AllowListFailure(cid, "ALREADY_USER"));
      } catch (IllegalArgumentException e) {
        failed.add(new AllowListFailure(cid, "INVALID_CID"));
      }
    }

    return new AllowListResult(added, failed);
  }

  @DeleteMapping("/{cid}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeAllowedUser(@PathVariable("cid") String cid) {
    accessGuard.requireScope(ApiKeyScope.ALLOWLIST_WRITE);

    try {
      allowListFacade.removeFromAllowList(cid);
    } catch (AllowListRepository.NotOnAllowListException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CID not on allowlist");
    } catch (AllowListRepository.HasActivationCodeException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "CID already has an activation code");
    }
  }

  public record AddAllowListRequest(List<String> cids) {}

  public record AllowListFailure(String cid, String reason) {}

  public record AllowListResult(List<String> added, List<AllowListFailure> failed) {}
}
