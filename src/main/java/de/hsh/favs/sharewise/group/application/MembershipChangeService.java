package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.api.RefusalReason;
import de.hsh.favs.sharewise.group.domain.DomainException;
import de.hsh.favs.sharewise.group.domain.ErrorCode;
import de.hsh.favs.sharewise.group.domain.Group;
import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.group.domain.MembershipChange;
import de.hsh.favs.sharewise.group.domain.UserId;
import de.hsh.favs.sharewise.group.persistence.ExpenseApprovalRepository;
import de.hsh.favs.sharewise.group.persistence.GroupRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leaving, removing and archiving: a saga with settlement, because only its ledger knows
 * whether a balance is 0 (R11, L4; design 2027-01-01-move-group, section 7). group asks,
 * answers 202, and finishes when settlement's answer arrives, or after
 * {@link #ANSWER_DEADLINE}.
 * <p>
 * Every step locks the group row first and reads the running change under the lock. An
 * answer and the deadline can come at the same moment; the second finds the change gone.
 */
@Service
public class MembershipChangeService {

	/** How long settlement has for its answer; then the change is refused. */
	static final Duration ANSWER_DEADLINE = Duration.ofSeconds(30);

	private final GroupRepository groups;

	private final ExpenseApprovalRepository approvals;

	private final GroupOutbox outbox;

	private final Clock clock;

	MembershipChangeService(GroupRepository groups, ExpenseApprovalRepository approvals, GroupOutbox outbox,
			Clock clock) {
		this.groups = groups;
		this.approvals = approvals;
		this.outbox = outbox;
		this.clock = clock;
	}

	/**
	 * The caller asks to leave the group (J10).
	 * @throws DomainException GROUP_NOT_FOUND, NOT_A_MEMBER, GROUP_ARCHIVED, LAST_ADMIN
	 * or MEMBERSHIP_CHANGE_PENDING
	 */
	@Transactional
	public void requestLeave(GroupId groupId, UserId caller) {
		Group group = lockedGroup(groupId);
		ask(group, group.requestLeave(caller, openBookingsOf(groupId, caller), clock.instant()));
	}

	/**
	 * An admin asks to remove another member (J11).
	 * @throws DomainException GROUP_NOT_FOUND, NOT_A_MEMBER, NOT_AN_ADMIN,
	 * GROUP_ARCHIVED, CANNOT_REMOVE_YOURSELF, MEMBER_NOT_FOUND, CANNOT_REMOVE_ADMIN or
	 * MEMBERSHIP_CHANGE_PENDING
	 */
	@Transactional
	public void requestRemoval(GroupId groupId, UserId caller, UserId member) {
		Group group = lockedGroup(groupId);
		ask(group, group.requestRemoval(member, caller, openBookingsOf(groupId, member), clock.instant()));
	}

	/**
	 * An admin asks to archive a closed group (J13).
	 * @throws DomainException GROUP_NOT_FOUND, NOT_A_MEMBER, NOT_AN_ADMIN,
	 * GROUP_ARCHIVED, GROUP_NOT_CLOSED or MEMBERSHIP_CHANGE_PENDING
	 */
	@Transactional
	public void requestArchive(GroupId groupId, UserId caller) {
		Group group = lockedGroup(groupId);
		ask(group, group.requestArchive(caller, approvals.findReferences(groupId.value()), clock.instant()));
	}

	/** Every balance is 0 and every booking asked about is booked. */
	@Transactional
	void confirmed(GroupId groupId, UUID changeId) {
		finish(groupId, changeId, List.of(), (group, change) -> {
			outbox.send(group, group.completeChange(change, clock.instant()));
		});
	}

	/** A balance is not 0, and every booking asked about is booked. */
	@Transactional
	void balanceNotZero(GroupId groupId, UUID changeId) {
		finish(groupId, changeId, List.of(), refuse(RefusalReason.BALANCE_NOT_ZERO));
	}

	/** Something is still on its way; {@code waitingFor} names all of it. */
	@Transactional
	void notYet(GroupId groupId, UUID changeId, Collection<UUID> waitingFor) {
		finish(groupId, changeId, waitingFor, refuse(RefusalReason.TRY_AGAIN));
	}

	/** The groups with a change that has waited too long for its answer. */
	@Transactional(readOnly = true)
	List<UUID> findGroupsWithOverdueChanges() {
		return groups.findIdsWithChangesStartedBefore(deadline());
	}

	/** Refuses the group's changes that have waited too long for their answer. */
	@Transactional
	void refuseOverdueChanges(UUID groupId) {
		groups.findByIdForUpdate(groupId)
			.ifPresent(group -> group.refuseChangesStartedBefore(deadline(), clock.instant())
				.forEach(refused -> outbox.send(group, refused)));
	}

	private Instant deadline() {
		return clock.instant().minus(ANSWER_DEADLINE);
	}

	private void ask(Group group, MembershipChange change) {
		outbox.askForZeroBalance(group, change);
	}

	private List<UUID> openBookingsOf(GroupId groupId, UserId person) {
		return approvals.findReferencesInvolving(groupId.value(), person.value());
	}

	private BiConsumer<Group, MembershipChange> refuse(RefusalReason reason) {
		return (group, change) -> {
			outbox.send(group, group.refuseChange(change, reason, clock.instant()));
		};
	}

	/**
	 * Ends the change the answer is about and takes what settlement has booked off the
	 * approval list: everything it was asked about except {@code notBooked}. An answer to
	 * a change that has ended already is ignored.
	 */
	private void finish(GroupId groupId, UUID changeId, Collection<UUID> notBooked,
			BiConsumer<Group, MembershipChange> end) {
		groups.findByIdForUpdate(groupId.value()).ifPresent(group -> group.change(changeId).ifPresent(change -> {
			Set<UUID> open = Set.copyOf(notBooked);
			approvals.deleteAllByIdInBatch(
					change.bookingReferences().stream().filter(reference -> !open.contains(reference)).toList());
			end.accept(group, change);
		}));
	}

	private Group lockedGroup(GroupId groupId) {
		return groups.findByIdForUpdate(groupId.value())
			.orElseThrow(() -> new DomainException(ErrorCode.GROUP_NOT_FOUND, "Group not found"));
	}

}
