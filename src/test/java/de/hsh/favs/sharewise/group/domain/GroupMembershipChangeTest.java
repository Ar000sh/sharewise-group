package de.hsh.favs.sharewise.group.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.MutableClock;
import de.hsh.favs.sharewise.group.api.GroupArchived;
import de.hsh.favs.sharewise.group.api.GroupRole;
import de.hsh.favs.sharewise.group.api.GroupStatus;
import de.hsh.favs.sharewise.group.api.MemberLeft;
import de.hsh.favs.sharewise.group.api.MemberRemoved;
import de.hsh.favs.sharewise.group.api.MembershipChangeRefused;
import de.hsh.favs.sharewise.group.api.MembershipChangeType;
import de.hsh.favs.sharewise.group.api.RefusalReason;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Leaving, removing and archiving: what the group refuses at once, what is allowed while
 * settlement is asked, and how the change ends.
 */
class GroupMembershipChangeTest {

	static final Instant NOW = MutableClock.START;

	static final List<UUID> NO_BOOKINGS = List.of();

	UserId alice = AccountFixture.alice().userId();

	UserId bob = AccountFixture.bob().userId();

	UserId carol = AccountFixture.carol().userId();

	Group trip;

	@BeforeEach
	void setUp() {
		trip = new GroupFixture().withCreator(alice).withMember(bob).withMember(carol).build();
	}

	@Test
	void whoAsksToLeaveIsLeavingAndStillBelongsToTheGroup() {
		// when
		UUID booking = UUID.randomUUID();
		MembershipChange change = trip.requestLeave(bob, List.of(booking), NOW);

		// then
		assertThat(change.change()).isEqualTo(MembershipChangeType.LEAVE);
		assertThat(change.member()).isEqualTo(bob);
		assertThat(change.bookingReferences()).containsExactly(booking);
		assertThat(statusOf(bob)).isEqualTo(MembershipStatus.LEAVING);
		assertThat(trip.hasMember(bob)).isTrue();
		assertThat(trip.hasActiveMember(bob)).isFalse();
		assertThat(trip.memberCount()).isEqualTo(3);
		assertThat(trip.formerMemberships()).isEmpty();
	}

	@Test
	void aConfirmedLeaveMakesAFormerMemberAndEndsTheChange() {
		// given
		MembershipChange change = trip.requestLeave(bob, NO_BOOKINGS, NOW);

		// when
		var outcome = trip.completeChange(change, NOW);

		// then
		assertThat(outcome).isEqualTo(new MemberLeft(trip.groupId(), bob, NOW));
		assertThat(trip.hasMember(bob)).isFalse();
		assertThat(trip.formerMemberships()).extracting(Membership::userId).containsExactly(bob);
		assertThat(trip.change(change.id())).isEmpty();
	}

	@Test
	void aRefusedLeaveMakesAnOrdinaryMemberAgainAndTellsWhoAsked() {
		// given
		MembershipChange change = trip.requestLeave(bob, NO_BOOKINGS, NOW);

		// when
		var refused = trip.refuseChange(change, RefusalReason.BALANCE_NOT_ZERO, NOW);

		// then
		assertThat(refused).isEqualTo(new MembershipChangeRefused(trip.groupId(), bob, MembershipChangeType.LEAVE,
				RefusalReason.BALANCE_NOT_ZERO, NOW));
		assertThat(trip.hasActiveMember(bob)).isTrue();
		assertThat(trip.change(change.id())).isEmpty();
	}

	@Test
	void aConfirmedRemovalNamesTheAdminAndARefusedOneTellsTheAdmin() {
		// when / then
		assertThat(trip.completeChange(trip.requestRemoval(bob, alice, NO_BOOKINGS, NOW), NOW))
			.isEqualTo(new MemberRemoved(trip.groupId(), bob, alice, NOW));
		assertThat(trip.refuseChange(trip.requestRemoval(carol, alice, NO_BOOKINGS, NOW), RefusalReason.TRY_AGAIN, NOW))
			.isEqualTo(new MembershipChangeRefused(trip.groupId(), alice, MembershipChangeType.REMOVE,
					RefusalReason.TRY_AGAIN, NOW));
		assertThat(trip.hasMember(bob)).isFalse();
		assertThat(trip.hasActiveMember(carol)).isTrue();
	}

	@Test
	void theLastAdminCannotLeaveWhileOthersRemain() {
		refused(ErrorCode.LAST_ADMIN, () -> trip.requestLeave(alice, NO_BOOKINGS, NOW));
		assertThat(trip.hasActiveMember(alice)).isTrue();
	}

	@Test
	void ofTwoAdminsWhoLeaveAtTheSameTimeTheSecondIsTheLastAdmin() {
		// given
		trip.promoteToAdmin(bob, alice, NOW);

		// when
		trip.requestLeave(alice, NO_BOOKINGS, NOW);

		// then
		refused(ErrorCode.LAST_ADMIN, () -> trip.requestLeave(bob, NO_BOOKINGS, NOW));
		assertThat(trip.hasActiveAdmin(bob)).isTrue();
	}

	@Test
	void theOnlyMemberMayLeave() {
		// given
		Group alone = new GroupFixture().withCreator(alice).build();

		// when
		alone.completeChange(alone.requestLeave(alice, NO_BOOKINGS, NOW), NOW);

		// then
		assertThat(alone.currentMemberships()).isEmpty();
	}

	@Test
	void whenSomebodyJoinedWhileTheOnlyAdminWasLeavingTheLeaveIsRefused() {
		// given Bob was invited before Alice asked to leave her one-person group
		Group alone = new GroupFixture().withCreator(alice).build();
		Invitation invitation = alone.inviteMember(bob, alice, GroupRole.MEMBER, NOW).invitation();
		MembershipChange change = alone.requestLeave(alice, NO_BOOKINGS, NOW);
		alone.acceptInvitation(invitation.id(), bob, NOW);

		// when
		var outcome = alone.completeChange(change, NOW);

		// then Bob does not end up in a group without an admin (R12)
		assertThat(outcome).isEqualTo(new MembershipChangeRefused(alone.groupId(), alice, MembershipChangeType.LEAVE,
				RefusalReason.TRY_AGAIN, NOW));
		assertThat(alone.hasActiveAdmin(alice)).isTrue();
	}

	@Test
	void aStrangerCannotLeave() {
		refused(ErrorCode.NOT_A_MEMBER, () -> trip.requestLeave(new UserId(UUID.randomUUID()), NO_BOOKINGS, NOW));
	}

	@Test
	void onlyAnAdminRemovesAndNeitherThemselvesNorAnotherAdminNorAStranger() {
		// given
		trip.promoteToAdmin(bob, alice, NOW);

		// when / then
		refused(ErrorCode.NOT_AN_ADMIN, () -> trip.requestRemoval(bob, carol, NO_BOOKINGS, NOW));
		refused(ErrorCode.CANNOT_REMOVE_YOURSELF, () -> trip.requestRemoval(alice, alice, NO_BOOKINGS, NOW));
		refused(ErrorCode.CANNOT_REMOVE_ADMIN, () -> trip.requestRemoval(bob, alice, NO_BOOKINGS, NOW));
		refused(ErrorCode.MEMBER_NOT_FOUND,
				() -> trip.requestRemoval(new UserId(UUID.randomUUID()), alice, NO_BOOKINGS, NOW));
		assertThat(trip.currentMemberships()).allMatch(Membership::isActiveMember);
	}

	@Test
	void whoIsLeavingCanChangeNothingAndNobodyCanChangeThem() {
		// given Bob, an admin, and Carol are leaving
		trip.promoteToAdmin(bob, alice, NOW);
		trip.requestLeave(bob, NO_BOOKINGS, NOW);
		trip.requestLeave(carol, NO_BOOKINGS, NOW);

		// when / then
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requireAdmin(bob));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.closeForSettlement(bob, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestLeave(bob, NO_BOOKINGS, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.promoteToAdmin(carol, alice, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestRemoval(carol, alice, NO_BOOKINGS, NOW));
		refused(ErrorCode.ALREADY_MEMBER, () -> trip.inviteMember(carol, alice, GroupRole.MEMBER, NOW));
	}

	@Test
	void aGroupIsArchivedOnlyWhenTheArchiveIsConfirmed() {
		// given
		trip.closeForSettlement(alice, NOW);

		// when
		MembershipChange change = trip.requestArchive(alice, NO_BOOKINGS, NOW);

		// then
		assertThat(trip.isArchiving()).isTrue();
		assertThat(trip.status()).isEqualTo(GroupStatus.CLOSED_FOR_SETTLEMENT);
		assertThat(trip.completeChange(change, NOW)).isEqualTo(new GroupArchived(trip.groupId(), alice, NOW));
		assertThat(trip.isArchiving()).isFalse();
		assertThat(trip.status()).isEqualTo(GroupStatus.ARCHIVED);
	}

	@Test
	void aRefusedArchiveLeavesTheGroupClosed() {
		// given
		trip.closeForSettlement(alice, NOW);

		// when
		trip.refuseChange(trip.requestArchive(alice, NO_BOOKINGS, NOW), RefusalReason.BALANCE_NOT_ZERO, NOW);

		// then
		assertThat(trip.isArchiving()).isFalse();
		assertThat(trip.status()).isEqualTo(GroupStatus.CLOSED_FOR_SETTLEMENT);
	}

	@Test
	void anOpenGroupCannotBeArchived() {
		refused(ErrorCode.GROUP_NOT_CLOSED, () -> trip.requestArchive(alice, NO_BOOKINGS, NOW));
	}

	@Test
	void whileAnArchiveIsCheckedNobodyLeavesAndTheGroupIsNotReopened() {
		// given
		trip.closeForSettlement(alice, NOW);
		trip.requestArchive(alice, NO_BOOKINGS, NOW);

		// when / then
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.reopenGroup(alice, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestArchive(alice, NO_BOOKINGS, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestLeave(bob, NO_BOOKINGS, NOW));
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestRemoval(bob, alice, NO_BOOKINGS, NOW));
		assertThat(trip.hasActiveMember(bob)).isTrue();
	}

	@Test
	void whileSomebodyLeavesTheGroupCanBeClosedButNotArchived() {
		// given
		trip.requestLeave(bob, NO_BOOKINGS, NOW);

		// when
		trip.closeForSettlement(alice, NOW);

		// then
		refused(ErrorCode.MEMBERSHIP_CHANGE_PENDING, () -> trip.requestArchive(alice, NO_BOOKINGS, NOW));
	}

	@Test
	void onlyChangesThatWaitedTooLongAreRefused() {
		// given Bob asked before the deadline, Carol exactly at it
		Instant deadline = NOW.plusSeconds(1);
		trip.requestLeave(bob, NO_BOOKINGS, NOW);
		trip.requestLeave(carol, NO_BOOKINGS, deadline);

		// when
		var refused = trip.refuseChangesStartedBefore(deadline, deadline);

		// then
		assertThat(refused).containsExactly(new MembershipChangeRefused(trip.groupId(), bob, MembershipChangeType.LEAVE,
				RefusalReason.TRY_AGAIN, deadline));
		assertThat(statusOf(bob)).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(statusOf(carol)).isEqualTo(MembershipStatus.LEAVING);
	}

	private MembershipStatus statusOf(UserId user) {
		return trip.memberships().stream().filter(m -> m.userId().equals(user)).findFirst().orElseThrow().status();
	}

	private static void refused(ErrorCode code, ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class,
				e -> assertThat(e.code()).isEqualTo(code));
	}

}
