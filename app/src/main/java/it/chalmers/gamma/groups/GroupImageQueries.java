package it.chalmers.gamma.groups;

import it.chalmers.gamma.images.ImageUri;
import java.util.List;
import java.util.Optional;

public interface GroupImageQueries {
  record Images(Optional<ImageUri> avatar, Optional<ImageUri> banner) {}

  Optional<Images> imagesOf(GroupId group);

  List<Images> uploadsOf(SuperGroupId superGroup);
}
