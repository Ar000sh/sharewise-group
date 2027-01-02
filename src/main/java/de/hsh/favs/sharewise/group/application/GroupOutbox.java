package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.api.GroupArchived;
import de.hsh.favs.sharewise.group.api.GroupClosedForSettlement;
import de.hsh.favs.sharewise.group.api.GroupCreated;
import de.hsh.favs.sharewise.group.api.GroupReopened;
import de.hsh.favs.sharewise.group.api.InvitationDeclined;
import de.hsh.favs.sharewise.group.api.MemberJoined;
import de.hsh.favs.sharewise.group.api.MemberLeft;
import de.hsh.favs.sharewise.group.api.MemberPromoted;
import de.hsh.favs.sharewise.group.api.MemberRemoved;
import de.hsh.favs.sharewise.group.api.MembershipChangeOutcome;
import de.hsh.favs.sharewise.group.api.MembershipChangeRefused;
import de.hsh.favs.sharewise.group.api.MembershipChangeType;
import de.hsh.favs.sharewise.group.domain.Group;
import de.hsh.favs.sharewise.group.domain.Membership;
import de.hsh.favs.sharewise.group.domain.MembershipChange;
import de.hsh.favs.sharewise.group.domain.UserId;
import de.hsh.favs.sharewise.messaging.Outbox;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Writes the group's events to the outbox with the bodies of messages.md
 * (docs/specs/2026-12-20-microservices-tooling of the sharewise repository). It runs in
 * the transaction of the change, so the change and its message are saved together or not
 * at all. The group's name and active members travel along, so no receiver has to ask.
 */
@Component
class GroupOutbox {

	private final Outbox outbox;

	GroupOutbox(Outbox outbox) {
		this.outbox = outbox;
	}

	void send(Group group, GroupCreated event) {
		outbox.event("group.created", 1, new GroupCreatedBody(id(group), name(group), event.creator().value()));
	}

	void send(Group group, MemberJoined event) {
		outbox.event("group.member-joined", 1, new MemberJoinedBody(id(group), name(group), event.userId().value(),
				event.role().name(), valueOrNull(event.invitedBy())));
	}

	void send(Group group, InvitationDeclined event) {
		outbox.event("group.invitation-declined", 1, new InvitationDeclinedBody(id(group), name(group),
				event.invitationId().value(), event.invitee().value(), event.invitedBy().value()));
	}

	void send(Group group, MemberPromoted event) {
		outbox.event("group.member-promoted", 1,
				new MemberPromotedBody(id(group), name(group), event.userId().value(), event.promotedBy().value()));
	}

	void send(Group group, MemberRemoved event) {
		outbox.event("group.member-removed", 1,
				new MemberRemovedBody(id(group), name(group), event.userId().value(), event.removedBy().value()));
	}

	void send(Group group, MemberLeft event) {
		outbox.event("group.member-left", 1, new MemberLeftBody(id(group), name(group), event.userId().value()));
	}

	void send(Group group, GroupClosedForSettlement event) {
		outbox.event("group.closed-for-settlement", 1, new GroupClosedForSettlementBody(id(group), name(group),
				event.closedBy().value(), activeMembers(group)));
	}

	void send(Group group, GroupReopened event) {
		outbox.event("group.reopened", 1,
				new GroupReopenedBody(id(group), name(group), event.reopenedBy().value(), activeMembers(group)));
	}

	void send(Group group, GroupArchived event) {
		outbox.event("group.archived", 1,
				new GroupArchivedBody(id(group), name(group), event.archivedBy().value(), activeMembers(group)));
	}

	/** Tells everybody how a checked change ended. */
	void send(Group group, MembershipChangeOutcome outcome) {
		switch (outcome) {
			case MemberLeft left -> send(group, left);
			case MemberRemoved removed -> send(group, removed);
			case GroupArchived archived -> send(group, archived);
			case MembershipChangeRefused refused ->
				outbox.event("group.membership-change-refused", 1, new MembershipChangeRefusedBody(id(group),
						name(group), refused.requestedBy().value(), refused.change().name(), refused.reason().name()));
		}
	}

	/**
	 * Asks settlement whether the change may happen; the answer carries the change's id
	 * back as the correlation id. An archive is about everybody in the group.
	 */
	void askForZeroBalance(Group group, MembershipChange change) {
		List<UUID> members = change.change() == MembershipChangeType.ARCHIVE ? activeMembers(group)
				: List.of(change.member().value());
		outbox.command("settlement", "settlement.confirm-zero-balance", 1,
				new ConfirmZeroBalanceBody(id(group), members, change.bookingReferences()), change.id().toString());
	}

	private static UUID id(Group group) {
		return group.groupId().value();
	}

	private static String name(Group group) {
		return group.name().value();
	}

	private static List<UUID> activeMembers(Group group) {
		return group.currentMemberships().stream().map(Membership::userId).map(UserId::value).toList();
	}

	private static UUID valueOrNull(UserId user) {
		return user == null ? null : user.value();
	}

	private record GroupCreatedBody(UUID groupId, String groupName, UUID creator) {
	}

	private record MemberJoinedBody(UUID groupId, String groupName, UUID userId, String role, UUID invitedBy) {
	}

	private record InvitationDeclinedBody(UUID groupId, String groupName, UUID invitationId, UUID invitee,
			UUID invitedBy) {
	}

	private record MemberPromotedBody(UUID groupId, String groupName, UUID userId, UUID promotedBy) {
	}

	private record MemberRemovedBody(UUID groupId, String groupName, UUID userId, UUID removedBy) {
	}

	private record MemberLeftBody(UUID groupId, String groupName, UUID userId) {
	}

	private record MembershipChangeRefusedBody(UUID groupId, String groupName, UUID userId, String change,
			String reason) {
	}

	private record ConfirmZeroBalanceBody(UUID groupId, List<UUID> members, List<UUID> bookingReferences) {
	}

	private record GroupClosedForSettlementBody(UUID groupId, String groupName, UUID closedBy,
			List<UUID> activeMembers) {
	}

	private record GroupReopenedBody(UUID groupId, String groupName, UUID reopenedBy, List<UUID> activeMembers) {
	}

	private record GroupArchivedBody(UUID groupId, String groupName, UUID archivedBy, List<UUID> activeMembers) {
	}

}
