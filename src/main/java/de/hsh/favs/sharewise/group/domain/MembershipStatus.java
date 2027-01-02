package de.hsh.favs.sharewise.group.domain;

/**
 * Whether a person is currently in the group. Somebody who leaves or is removed is
 * LEAVING while settlement checks their balance (R11); then they are a FORMER_MEMBER, or
 * ACTIVE again when the check refuses. Accepting a new invitation turns a former member
 * back (design 2026-11-28 M3).
 */
public enum MembershipStatus {

	ACTIVE, LEAVING, FORMER_MEMBER

}
