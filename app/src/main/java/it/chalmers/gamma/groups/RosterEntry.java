package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.PublicProfile;
import org.jspecify.annotations.Nullable;

record RosterEntry(PublicProfile user, Post post, @Nullable String unofficialPostName) {}
