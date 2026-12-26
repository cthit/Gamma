package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.images.ImageStore;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.images.StoredImage;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import java.io.IOException;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class GroupImages {
  private static final Logger LOGGER = LoggerFactory.getLogger(GroupImages.class);

  public enum Kind {
    AVATAR("avatar_uri", ImageUri.DEFAULT_GROUP_AVATAR),
    BANNER("banner_uri", ImageUri.DEFAULT_GROUP_BANNER);

    private final String column;
    private final ImageUri fallback;

    Kind(String column, ImageUri fallback) {
      this.column = column;
      this.fallback = fallback;
    }
  }

  record Changed(String imageVersion, OptionalInt groupVersion) {}

  private final Db db;
  private final Groups groups;
  private final ImageStore images;
  private final TransactionOperations transactions;

  GroupImages(Db db, Groups groups, ImageStore images, TransactionOperations transactions) {
    this.db = db;
    this.groups = groups;
    this.images = images;
    this.transactions = transactions;
  }

  public StoredImage ofGroup(GroupId group, Kind kind) {
    var image =
        this.db.find(
            """
            SELECT i.%s AS image
            FROM g_group g LEFT JOIN g_current_group_images i USING (group_id)
            WHERE g.group_id=?
            """
                .formatted(kind.column),
            row -> row.text("image") == null ? kind.fallback : new ImageUri(row.text("image")),
            group);
    return this.images.read(image.orElseThrow());
  }

  public StoredImage ofSuperGroup(SuperGroupId superGroup, Kind kind) {
    var image =
        this.db.find(
            """
            SELECT i.%1$s AS image
            FROM g_group g JOIN g_current_group_images i USING (group_id)
            WHERE g.super_group_id=? AND i.%1$s IS NOT NULL
            ORDER BY random() LIMIT 1
            """
                .formatted(kind.column),
            row -> new ImageUri(row.text("image")),
            superGroup);
    return this.images.read(image.orElse(kind.fallback));
  }

  Changed set(GroupId group, Kind kind, byte[] file) {
    requireAdminOrMember(group);
    var image = this.images.save(file);
    try {
      return this.transactions.execute(transaction -> replaceImage(group, kind, image));
    } catch (Refusal refusal) {
      discardRejectedUpload(image);
      throw refusal;
    }
  }

  Changed remove(GroupId group, Kind kind) {
    return this.transactions.execute(transaction -> {
      this.groups.lockExisting(group);
      boolean hasImage =
          this.db.exists(
              "SELECT 1 FROM g_current_group_images WHERE group_id=? AND "
                  + kind.column
                  + " IS NOT NULL",
              group);
      if (!hasImage) {
        requireAdminOrMember(group);
        return new Changed(kind.fallback.version(), OptionalInt.empty());
      }
      return replaceImage(group, kind, null);
    });
  }

  private Changed replaceImage(GroupId group, Kind kind, @Nullable ImageUri image) {
    int version = this.groups.lockAndIncrementVersion(group);
    requireAdminOrMember(group);
    store(group, kind, image);
    return new Changed((image == null ? kind.fallback : image).version(), OptionalInt.of(version));
  }

  private void requireAdminOrMember(GroupId group) {
    if (Caller.isAdmin()) return;
    boolean isMember =
        this.db.exists(
            "SELECT 1 FROM g_membership WHERE group_id=? AND user_id=?", group, Caller.me());
    if (!isMember) throw Refusal.denied();
  }

  private void store(GroupId group, Kind kind, @Nullable ImageUri image) {
    var uri = image == null ? null : image.value();
    int changed =
        this.db.update(
            """
            UPDATE g_group_images_uri i SET %s=?,version=coalesce(i.version,0)+1,
                   updated_at=greatest(clock_timestamp()::timestamp, i.updated_at + interval '1 microsecond')
            FROM g_current_group_images current_pair
            WHERE i.group_id=? AND i.group_id=current_pair.group_id
              AND i.avatar_uri IS NOT DISTINCT FROM current_pair.avatar_uri
              AND i.banner_uri IS NOT DISTINCT FROM current_pair.banner_uri
            """
                .formatted(kind.column),
            uri,
            group);
    if (changed > 0) return;
    this.db.update(
        """
        INSERT INTO g_group_images_uri(group_id,%s,version,created_at,updated_at)
        VALUES(?,?,1,now(),now())
        """
            .formatted(kind.column),
        group,
        uri);
  }

  private void discardRejectedUpload(ImageUri image) {
    try {
      this.images.remove(image);
    } catch (IOException e) {
      LOGGER.warn("The image {} could not be deleted; it is left for the cleanup", image.value());
    }
  }
}
