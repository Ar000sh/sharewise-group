package de.hsh.favs.sharewise.group.api;

/**
 * How a checked change ended: it happened, or it was refused.
 */
public sealed interface MembershipChangeOutcome
		permits MemberLeft, MemberRemoved, GroupArchived, MembershipChangeRefused {

}
