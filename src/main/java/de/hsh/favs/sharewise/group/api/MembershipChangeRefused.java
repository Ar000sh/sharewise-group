package de.hsh.favs.sharewise.group.api;

import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.group.domain.UserId;
import java.time.Instant;

/**
 * A leave, a removal or an archive was checked and did not happen; everything is as
 * before. {@code requestedBy} is who asked for it and is told.
 */
public record MembershipChangeRefused(GroupId groupId, UserId requestedBy, MembershipChangeType change,
		RefusalReason reason, Instant occurredAt) implements MembershipChangeOutcome {

}
