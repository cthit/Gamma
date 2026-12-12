package it.chalmers.gamma.app.image;

import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.List;
import java.util.Optional;

public interface GroupImageQueries {
  record Images(Optional<ImageUri> avatar, Optional<ImageUri> banner) {}

  Optional<Images> imagesOf(GroupId group);

  List<Images> uploadsOf(SuperGroupId superGroup);
}
