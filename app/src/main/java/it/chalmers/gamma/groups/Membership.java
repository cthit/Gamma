package it.chalmers.gamma.groups;

import org.jspecify.annotations.Nullable;

/** One post that a person has or had in a group. */
public record Membership(GroupSummary group, Post post, @Nullable String unofficialPostName) {}
