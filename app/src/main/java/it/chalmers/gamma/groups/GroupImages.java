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

/**
 * The avatar and the banner of each group. Its members and administrators may change them.
 *
 * <p>The database queues the file of an image for removal when the group no longer uses it.
 */
@Service
public class GroupImages {
  private static final Logger LOGGER = LoggerFactory.getLogger(GroupImages.class);

  /**
   * One pair per group, even when older data has several rows. Use it for files and their versions.
   */
  public static final String CURRENT =
      """
      (SELECT DISTINCT ON (group_id) group_id, avatar_uri, banner_uri
       FROM g_group_images_uri
       ORDER BY group_id, updated_at DESC, created_at DESC, version DESC NULLS LAST,
                avatar_uri, banner_uri)
      """;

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

  /** The image the group has now. The version of the group is only there if it was raised. */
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
            FROM g_group g LEFT JOIN %s i USING (group_id)
            WHERE g.group_id=?
            """
                .formatted(kind.column, CURRENT),
            row -> row.text("image") == null ? kind.fallback : new ImageUri(row.text("image")),
            group);
    return this.images.read(image.orElseThrow());
  }

  /** A super group has no images of its own, so it shows that of any of its groups. */
  public StoredImage ofSuperGroup(SuperGroupId superGroup, Kind kind) {
    var image =
        this.db.find(
            """
            SELECT i.%1$s AS image
            FROM g_group g JOIN %2$s i USING (group_id)
            WHERE g.super_group_id=? AND i.%1$s IS NOT NULL
            ORDER BY random() LIMIT 1
            """
                .formatted(kind.column, CURRENT),
            row -> new ImageUri(row.text("image")),
            superGroup);
    return this.images.read(image.orElse(kind.fallback));
  }

  /** The file is saved before the transaction starts, so that nobody waits for it. */
  Changed set(GroupId group, Kind kind, byte[] file) {
    requireMayChange(group);
    var image = this.images.save(file);
    try {
      return this.transactions.execute(transaction -> change(group, kind, image));
    } catch (Refusal refusal) {
      removeFile(image);
      throw refusal;
    }
  }

  Changed remove(GroupId group, Kind kind) {
    return this.transactions.execute(transaction -> {
      // Even a no-op removal must distinguish a deleted group from one with no image.
      this.db
          .find("SELECT 1 FROM g_group WHERE group_id=? FOR NO KEY UPDATE", row -> true, group)
          .orElseThrow(Groups::notFound);
      boolean hasImage =
          this.db.exists(
              "SELECT 1 FROM g_group_images_uri WHERE group_id=? AND "
                  + kind.column
                  + " IS NOT NULL",
              group);
      if (!hasImage) {
        requireMayChange(group);
        return new Changed(kind.fallback.version(), OptionalInt.empty());
      }
      return change(group, kind, null);
    });
  }

  private Changed change(GroupId group, Kind kind, @Nullable ImageUri image) {
    int version = this.groups.countChange(group);
    // The caller may have been removed from the group while an upload waited for another change.
    requireMayChange(group);
    store(group, kind, image);
    return new Changed((image == null ? kind.fallback : image).version(), OptionalInt.of(version));
  }

  private void requireMayChange(GroupId group) {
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
            UPDATE g_group_images_uri SET %s=?,version=coalesce(version,0)+1,
                   updated_at=clock_timestamp()
            WHERE group_id=?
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

  private void removeFile(ImageUri image) {
    try {
      this.images.remove(image);
    } catch (IOException e) {
      LOGGER.warn("The image {} could not be deleted; it is left for the cleanup", image.value());
    }
  }
}
