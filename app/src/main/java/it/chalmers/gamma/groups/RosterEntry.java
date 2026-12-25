package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.PublicProfile;

public record RosterEntry(PublicProfile user, PostSummary post, String unofficialPostName) {}
