package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.PublicProfile;

public record RosterEntry(PublicProfile user, Post post, String unofficialPostName) {}
