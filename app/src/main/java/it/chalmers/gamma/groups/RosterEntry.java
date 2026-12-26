package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.PublicProfile;
import org.jspecify.annotations.Nullable;

/**
 * Someone's post in a group. Who has two posts there is in the group twice.
 *
 * @param unofficialPostName what the group itself calls the post, if it is something else
 */
public record RosterEntry(PublicProfile user, Post post, @Nullable String unofficialPostName) {}
