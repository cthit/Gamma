package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NOT_NULL;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.matches;
import static it.chalmers.gamma.platform.Rule.that;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Texts;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The posts and their order, which is 0, 1, 2 and so on without gaps.
 *
 * <p>Everything that touches the order takes {@link Lock#POSTS} first, so that two changes can't
 * give two posts the same place.
 */
@Service
public class Posts {
  static final Rule NAME = all(NOT_EMPTY, NO_HTML, atMost(2048));

  static final Rule EMAIL_PREFIX =
      all(
          NOT_NULL,
          NO_HTML,
          that(prefix -> prefix.length() <= 20, "Must be at most 20 characters"),
          matches(
              "^$|^(?:\\w+|\\w+\\.\\w+)+$",
              "Email prefix most be letters of a - z, and each word must be seperated by a dot"));

  private static final String SELECT =
      "SELECT " + Post.COLUMNS + " FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name";

  private final Db db;
  private final Texts texts;

  Posts(Db db, Texts texts) {
    this.db = db;
    this.texts = texts;
  }

  /** In their order. */
  public List<Post> list() {
    return this.db.list(SELECT + " ORDER BY p.post_order,p.post_id", Post::read);
  }

  Post get(PostId id) {
    return this.db.find(SELECT + " WHERE p.post_id=?", Post::read, id).orElseThrow(Post::notFound);
  }

  /** Those that do not exist are left out. */
  public Map<PostId, Post> find(Collection<PostId> ids) {
    if (ids.isEmpty()) return Map.of();
    return this.db.list(SELECT + " WHERE p.post_id = ANY (?)", Post::read, ids).stream()
        .collect(toUnmodifiableMap(post -> new PostId(post.id()), Function.identity()));
  }

  /** Adds it last. */
  @Transactional
  public void add(PostId id, Text name, String emailPrefix) {
    this.db.lock(Lock.POSTS);
    closeGaps();
    this.db.update(
        """
        INSERT INTO g_post(post_id,post_name,email_prefix,post_order,version,created_at,updated_at)
        VALUES(?,?,?,(SELECT count(*) FROM g_post),1,now(),now())
        """,
        id,
        this.texts.add(name),
        emailPrefix);
  }

  /** {@code version} is that of the post when the form was loaded. */
  @Transactional
  public void change(PostId id, int version, Text name, String emailPrefix) {
    int stored =
        this.db
            .find(
                "SELECT version FROM g_post WHERE post_id=? FOR NO KEY UPDATE",
                row -> row.number("version"),
                id)
            .orElseThrow(Post::notFound);
    if (stored != version) throw Refusal.changed();
    var text =
        this.db.get(
            """
            UPDATE g_post SET email_prefix=?,version=coalesce(version,0)+1,
                   updated_at=clock_timestamp()
            WHERE post_id=? RETURNING post_name
            """,
            row -> row.uuid("post_name"),
            emailPrefix,
            id);
    this.texts.change(text, name);
  }

  /**
   * Replaces the whole order.
   *
   * @param loaded the order when the page was loaded, if the page tells
   */
  @Transactional
  public void setOrder(List<PostId> order, Optional<List<PostId>> loaded) {
    this.db.lock(Lock.POSTS);
    var stored =
        this.db.list(
            "SELECT post_id FROM g_post ORDER BY post_order,post_id",
            row -> new PostId(row.uuid("post_id")));
    boolean sameAsLoaded = loaded.isEmpty() || loaded.get().equals(stored);
    boolean hasEveryPostOnce =
        order.size() == stored.size() && new HashSet<>(order).equals(new HashSet<>(stored));
    if (!sameAsLoaded || !hasEveryPostOnce) {
      throw Refusal.notPossible("The posts have changed. Reload the page and try again.");
    }
    this.db.update(
        """
        UPDATE g_post p SET post_order=n.position-1
        FROM unnest(?::uuid[]) WITH ORDINALITY AS n(post_id,position)
        WHERE n.post_id=p.post_id AND p.post_order IS DISTINCT FROM n.position-1
        """,
        order);
  }

  @Transactional
  public void delete(PostId id) {
    this.db.lock(Lock.POSTS);
    get(id);
    if (this.db.exists("SELECT 1 FROM g_membership WHERE post_id=?", id)) throw stillUsed();
    try {
      this.db.update("DELETE FROM g_post WHERE post_id=?", id);
    } catch (DataIntegrityViolationException e) {
      // Someone got the post after the check.
      if (Db.violates(e, "g_membership_post_id_fkey")) throw stillUsed();
      throw e;
    }
    closeGaps();
  }

  private static Refusal stillUsed() {
    return Refusal.notPossible(
        "Members of groups still have this post. Remove them from it first.");
  }

  private void closeGaps() {
    this.db.update(
        """
        UPDATE g_post p SET post_order=n.position
        FROM (SELECT post_id,row_number() OVER (ORDER BY post_order,post_id)-1 AS position
              FROM g_post) n
        WHERE n.post_id=p.post_id AND p.post_order IS DISTINCT FROM n.position
        """);
  }
}
