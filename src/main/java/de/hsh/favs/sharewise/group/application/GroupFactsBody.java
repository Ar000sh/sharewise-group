package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.Group;
import de.hsh.favs.sharewise.group.domain.UserId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The body of {@code expense.group-facts} and {@code settlement.group-facts}
 * (messages.md): the group's status, which of the asked people are active members, and
 * whether the person acting is an admin. The group reports facts and does not decide; the
 * service that asked applies its own rules to them (architecture design, section 4).
 */
record GroupFactsBody(UUID groupId, String groupStatus, List<UUID> activeMembers, boolean actorIsAdmin) {

	private static final String NOT_FOUND = "NOT_FOUND";

	static GroupFactsBody of(UUID groupId, Optional<Group> found, UUID actor, Collection<UUID> asked) {
		if (found.isEmpty()) {
			return new GroupFactsBody(groupId, NOT_FOUND, List.of(), false);
		}
		Group group = found.get();
		List<UUID> activeMembers = asked.stream()
			.distinct()
			.filter(user -> group.hasActiveMember(new UserId(user)))
			.toList();
		return new GroupFactsBody(groupId, group.status().name(), activeMembers,
				group.hasActiveAdmin(new UserId(actor)));
	}

}
