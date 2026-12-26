package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Lets another service add people to the allow list. The names in the records are the names in the
 * JSON.
 */
@PublicApi
@RequestMapping("/api/allow-list/v1")
class AllowListApiController {

  private static final Logger LOGGER = LoggerFactory.getLogger(AllowListApiController.class);

  private record Request(List<String> cids) {}

  private record Added(String name, int code) {}

  private final AllowList allowList;

  AllowListApiController(AllowList allowList) {
    this.allowList = allowList;
  }

  /** Only administrators may read the list, and they do it on the web. No key is enough. */
  @GetMapping
  public List<String> list() {
    throw Refusal.denied();
  }

  /** Answers with the cids that could not be added, if any. The others are added anyway. */
  @PostMapping
  public ResponseEntity<?> add(@RequestBody Request request) {
    var failed = new ArrayList<String>();
    for (String cid : request.cids()) {
      try {
        // A key of another type is answered as if every cid failed.
        Caller.service(ApiKeyType.ALLOW_LIST);
        Cid.RULE.require(cid);
        this.allowList.add(new Cid(cid));
        LOGGER.info("Added user {} to allow list", cid);
      } catch (RuntimeException e) {
        LOGGER.info("Failed to add {} to allow list", cid);
        failed.add(cid);
      }
    }
    if (!failed.isEmpty()) return new ResponseEntity<>(failed, HttpStatus.PARTIAL_CONTENT);
    return ResponseEntity.ok(new Added("ALLOW_LIST_ADDED_RESPONSE", 200));
  }
}
