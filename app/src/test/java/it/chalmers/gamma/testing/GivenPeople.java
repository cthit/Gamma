package it.chalmers.gamma.testing;

import java.util.UUID;

/** Accounts. All methods are called on {@link Given}. */
interface GivenPeople extends GivenSignIn {

  String PASSWORD_HASH = Given.quickHash(Given.PASSWORD);

  /** Someone who signs in with a password and a code by email. */
  default Person member(String cid) {
    return member(cid, cid, "Test", "Person");
  }

  default Person member(String cid, String nick, String firstName, String lastName) {
    if (!cid.matches("[a-z]{4,12}")) throw new IllegalArgumentException("Not a cid: " + cid);
    var person = new Person(UUID.randomUUID(), cid, cid + "@example.org");
    db().update(
            """
            INSERT INTO g_user(user_id,cid,password,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
            VALUES(?,?,?,?,?,?,?,'EN',2020,1,false,now(),now())
            """,
            person.uuid(),
            cid,
            PASSWORD_HASH,
            nick,
            firstName,
            lastName,
            person.email());
    return person;
  }

  default Person lockedMember(String cid) {
    var person = member(cid);
    locked(person);
    return person;
  }

  default void locked(Person person) {
    db().update("UPDATE g_user SET locked=true WHERE user_id=?", person.uuid());
  }

  /** An administrator, who always signs in with a passkey. */
  default Person admin(String cid) {
    var person = member(cid);
    adminRights(person);
    passkey(person);
    return person;
  }

  default void adminRights(Person person) {
    db().update("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  default void gdprTraining(Person person) {
    db().update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  /** Says which file is the avatar. The file itself does not have to exist. */
  default void avatar(Person person, String file) {
    db().update(
            "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at) VALUES(?,?,1,now(),now())",
            person.uuid(),
            file);
  }
}
