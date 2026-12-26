package it.chalmers.gamma.groups;

import java.util.List;

/** A group with those of its members that the caller may see, in the order of their posts. */
public record GroupRoster(GroupSummary group, List<RosterEntry> members) {}
