package it.chalmers.gamma.groups;

import java.util.List;

record GroupRoster(GroupSummary group, List<RosterEntry> members) {}
