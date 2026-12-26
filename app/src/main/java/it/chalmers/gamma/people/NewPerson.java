package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Email;

/** What {@link People} needs to know to add someone. */
public record NewPerson(
    UserId id, Cid cid, Person.Profile profile, int acceptanceYear, Email email) {}
