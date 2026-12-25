package it.chalmers.gamma.deletion;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.PrettyName;
import java.time.Instant;
import java.util.List;

public interface DataDeletionRequestRepository {

  void create(UserId userId, ClientUid clientUid, PrettyName clientName, DataDeletionReason reason);

  List<DataDeletionRequest> getAllOpen();

  List<DataDeletionRequest> getAllCleared();

  List<DataDeletionRequest> getOpenFor(UserId userId);

  boolean hasClearedFor(UserId userId);

  void clear(DataDeletionRequestId id, UserId clearedBy)
      throws RequestNotFoundException, AlreadyClearedException;

  void markReApproved(UserId userId, ClientUid clientUid);

  int removeClearedBefore(Instant before);

  class RequestNotFoundException extends Exception {}

  class AlreadyClearedException extends Exception {}
}
