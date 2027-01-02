package de.hsh.favs.sharewise.group.domain;

import de.hsh.favs.sharewise.group.api.GroupArchived;
import de.hsh.favs.sharewise.group.api.GroupClosedForSettlement;
import de.hsh.favs.sharewise.group.api.GroupCreated;
import de.hsh.favs.sharewise.group.api.GroupReopened;
import de.hsh.favs.sharewise.group.api.GroupRole;
import de.hsh.favs.sharewise.group.api.GroupStatus;
import de.hsh.favs.sharewise.group.api.InvitationDeclined;
import de.hsh.favs.sharewise.group.api.InvitationId;
import de.hsh.favs.sharewise.group.api.MemberInvited;
import de.hsh.favs.sharewise.group.api.MemberJoined;
import de.hsh.favs.sharewise.group.api.MemberLeft;
import de.hsh.favs.sharewise.group.api.MemberPromoted;
import de.hsh.favs.sharewise.group.api.MemberRemoved;
import de.hsh.favs.sharewise.group.api.MembershipChangeOutcome;
import de.hsh.favs.sharewise.group.api.MembershipChangeRefused;
import de.hsh.favs.sharewise.group.api.MembershipChangeType;
import de.hsh.favs.sharewise.group.api.RefusalReason;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A group of people who share expenses. Aggregate root of the group context: it owns its
 * {@link Membership}s and {@link Invitation}s, and every rule about who may join goes
 * through its operations. Each operation returns the domain event it produced; the caller
 * publishes it.
 * <p>
 * Leaving, removing and archiving need a zero balance, which only settlement knows (R11,
 * L4). They start a {@link MembershipChange}, and the answer completes or refuses it
 * (saga). Until then a person is LEAVING: they still <em>belong</em> to the group
 * ({@link #hasMember}: they see it and are told what happens), but no longer <em>act</em>
 * in it ({@link #hasActiveMember}).
 */
@Entity
@Table(name = "groups")
public class Group {

	/** The group together with the events of its creation. */
	public record Creation(Group group, GroupCreated groupCreated, MemberJoined creatorJoined) {

	}

	/** The invitation together with the event that announces it. */
	public record Invited(Invitation invitation, MemberInvited event) {

	}

	@Id
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private GroupStatus status;

	@Column(nullable = false, length = 3)
	private String currency;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	@JoinColumn(name = "group_id", nullable = false)
	@OrderBy("joinedAt ASC, userId ASC")
	private List<Membership> memberships = new ArrayList<>();

	@OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	@JoinColumn(name = "group_id", nullable = false)
	private List<Invitation> invitations = new ArrayList<>();

	@OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	@JoinColumn(name = "group_id", nullable = false)
	private List<MembershipChange> changes = new ArrayList<>();

	protected Group() {
	}

	/** Creates an OPEN group whose creator is its first member, with the ADMIN role. */
	public static Creation createGroup(GroupName name, Currency currency, UserId creator, Instant now) {
		Group group = new Group();
		group.id = UUID.randomUUID();
		group.name = name.value();
		group.status = GroupStatus.OPEN;
		group.currency = currency.getCurrencyCode();
		group.createdAt = now;
		group.memberships.add(new Membership(creator, GroupRole.ADMIN, now));
		return new Creation(group, new GroupCreated(group.groupId(), creator, now),
				new MemberJoined(group.groupId(), creator, GroupRole.ADMIN, null, now));
	}

	/**
	 * Fails unless {@code user} is an active admin. The service calls it before it looks
	 * up the person to invite, so a non-member learns nothing about which accounts exist.
	 * @throws DomainException NOT_A_MEMBER when the user is not in the group,
	 * MEMBERSHIP_CHANGE_PENDING when they are leaving it, NOT_AN_ADMIN when they are in
	 * it as a plain member
	 */
	public void requireAdmin(UserId user) {
		if (actingMembership(user).role() != GroupRole.ADMIN) {
			throw new DomainException(ErrorCode.NOT_AN_ADMIN, "Only an admin can do this");
		}
	}

	/** The membership of somebody who wants to change something in the group. */
	private Membership actingMembership(UserId user) {
		Membership membership = currentMembership(user)
			.orElseThrow(() -> new DomainException(ErrorCode.NOT_A_MEMBER, "You are not a member of this group"));
		if (!membership.isActiveMember()) {
			throw new DomainException(ErrorCode.MEMBERSHIP_CHANGE_PENDING,
					"You are leaving this group, this is still being checked");
		}
		return membership;
	}

	/** The membership of somebody an admin wants to change. */
	private Membership targetMembership(UserId user) {
		return currentMembership(user).orElseThrow(
				() -> new DomainException(ErrorCode.MEMBER_NOT_FOUND, "This person is not a member of this group"));
	}

	private Optional<Membership> currentMembership(UserId user) {
		return currentMemberships().stream().filter(m -> m.userId().equals(user)).findFirst();
	}

	/**
	 * Invites an existing account to join with {@code role}; valid for 7 days (R9). Only
	 * an admin may invite. An earlier invitation of the same person that is still open
	 * blocks it, one that expired or was answered does not.
	 * <p>
	 * The inviter is <em>not</em> checked here: the service calls {@link #requireAdmin}
	 * first, as its own step, before it looks up the invitee.
	 * @return the invitation and the {@link MemberInvited} event
	 * @throws DomainException GROUP_NOT_OPEN when the group is closed or archived (J3),
	 * ALREADY_MEMBER when the invitee already is a member, ALREADY_INVITED when the
	 * invitee has an open invitation to this group
	 */
	public Invited inviteMember(UserId invitee, UserId inviter, GroupRole role, Instant now) {
		requireOpenForNewMembers();
		if (hasMember(invitee)) {
			throw new DomainException(ErrorCode.ALREADY_MEMBER, "This person is already a member of this group");
		}
		if (!pendingInvitationsFor(invitee, now).isEmpty()) {
			throw new DomainException(ErrorCode.ALREADY_INVITED, "This person already has an open invitation");
		}
		Invitation invitation = Invitation.issue(invitee, role, inviter, now);
		invitations.add(invitation);
		return new Invited(invitation, new MemberInvited(groupId(), invitation.id(), invitee, inviter, role, now));
	}

	/**
	 * Makes a member an admin; one way, nobody is demoted. Only an admin may promote
	 * (J10). The checks run in this order: the promoter is an admin (NOT_A_MEMBER,
	 * NOT_AN_ADMIN), the group is not archived (GROUP_ARCHIVED, L6), the user is a member
	 * (MEMBER_NOT_FOUND), the user is not an admin yet (ALREADY_ADMIN) and not leaving
	 * (MEMBERSHIP_CHANGE_PENDING).
	 * @return the {@link MemberPromoted} event
	 */
	public MemberPromoted promoteToAdmin(UserId user, UserId promotedBy, Instant now) {
		requireAdmin(promotedBy);
		requireNotArchived();
		Membership membership = targetMembership(user);
		if (membership.role() == GroupRole.ADMIN) {
			throw new DomainException(ErrorCode.ALREADY_ADMIN, "This member is already an admin");
		}
		requireNoChangeFor(membership);
		membership.promoteToAdmin();
		return new MemberPromoted(groupId(), user, promotedBy, now);
	}

	/**
	 * Joins the user with the role the invitation carries (R9). The checks run in this
	 * order: the invitation exists, is for this user and still pending
	 * (INVITATION_NOT_FOUND), is not expired (INVITATION_EXPIRED), the user is not a
	 * member yet (ALREADY_MEMBER), and the group is OPEN (GROUP_NOT_OPEN, J3). A former
	 * member gets their old membership back with the invitation's role (design 2026-11-28
	 * M3).
	 * @return the {@link MemberJoined} event, carrying who invited the user
	 */
	public MemberJoined acceptInvitation(InvitationId invitationId, UserId user, Instant now) {
		Invitation invitation = invitation(invitationId);
		invitation.requireAnswerableBy(user, now);
		if (hasMember(user)) {
			throw new DomainException(ErrorCode.ALREADY_MEMBER, "You are already a member of this group");
		}
		requireOpenForNewMembers();
		invitation.accept();
		memberships.stream()
			.filter(m -> m.userId().equals(user))
			.findFirst()
			.ifPresentOrElse(former -> former.rejoin(invitation.role(), now),
					() -> memberships.add(new Membership(user, invitation.role(), now)));
		return new MemberJoined(groupId(), user, invitation.role(), invitation.createdBy(), now);
	}

	/**
	 * The member asks to leave the group (J10) and is LEAVING until settlement has
	 * answered. The last admin cannot leave while other members remain (R12). The checks
	 * run in this order: the user is an active member (NOT_A_MEMBER,
	 * MEMBERSHIP_CHANGE_PENDING), the group is not archived (GROUP_ARCHIVED, L6), they
	 * are not the last admin of a group with other members (LAST_ADMIN), no archive is
	 * being checked (MEMBERSHIP_CHANGE_PENDING).
	 * @param openBookings the approved bookings that involve them, maybe not booked yet
	 * @return the change settlement has to be asked about
	 * @throws DomainException NOT_A_MEMBER, GROUP_ARCHIVED, LAST_ADMIN,
	 * MEMBERSHIP_CHANGE_PENDING
	 */
	public MembershipChange requestLeave(UserId member, Collection<UUID> openBookings, Instant now) {
		Membership membership = actingMembership(member);
		requireNotArchived();
		if (leavesOthersWithoutAdmin(membership)) {
			throw new DomainException(ErrorCode.LAST_ADMIN, "Make another member an admin before you leave");
		}
		requireNotArchiving();
		membership.startLeaving();
		return start(new MembershipChange(MembershipChangeType.LEAVE, member, member, openBookings, now));
	}

	/**
	 * An admin asks to remove another member (J11), who is LEAVING until settlement has
	 * answered. An admin cannot remove themselves or another admin; an admin leaves on
	 * their own through {@link #requestLeave}, where R12 applies (design 2026-11-28 M5;
	 * admins protected 02.12.26). The checks run in this order: the caller is an admin
	 * (see {@link #requireAdmin}), the group is not archived (GROUP_ARCHIVED, L6), the
	 * target is not the caller (CANNOT_REMOVE_YOURSELF), the target is a member
	 * (MEMBER_NOT_FOUND), the target is no admin (CANNOT_REMOVE_ADMIN), the target is not
	 * leaving already and no archive is being checked (MEMBERSHIP_CHANGE_PENDING).
	 * @param openBookings the approved bookings that involve the target, maybe not booked
	 * yet
	 * @return the change settlement has to be asked about
	 * @throws DomainException NOT_A_MEMBER, NOT_AN_ADMIN, GROUP_ARCHIVED,
	 * CANNOT_REMOVE_YOURSELF, MEMBER_NOT_FOUND, CANNOT_REMOVE_ADMIN,
	 * MEMBERSHIP_CHANGE_PENDING
	 */
	public MembershipChange requestRemoval(UserId targetMember, UserId actingAdmin, Collection<UUID> openBookings,
			Instant now) {
		requireAdmin(actingAdmin);
		requireNotArchived();
		if (targetMember.equals(actingAdmin)) {
			throw new DomainException(ErrorCode.CANNOT_REMOVE_YOURSELF, "Use Leave group to leave it yourself");
		}
		Membership membership = targetMembership(targetMember);
		if (membership.role() == GroupRole.ADMIN) {
			throw new DomainException(ErrorCode.CANNOT_REMOVE_ADMIN, "An admin cannot remove another admin");
		}
		requireNoChangeFor(membership);
		requireNotArchiving();
		membership.startLeaving();
		return start(new MembershipChange(MembershipChangeType.REMOVE, targetMember, actingAdmin, openBookings, now));
	}

	/**
	 * An admin asks to archive a closed group (J13, L5); archiving is final (L6). The
	 * group stays closed until settlement has answered that every balance is 0 (L4);
	 * former members are at zero by R11. The checks run in this order: the caller is an
	 * admin (see {@link #requireAdmin}), the group is not archived (GROUP_ARCHIVED), it
	 * is closed (GROUP_NOT_CLOSED), no other change is being checked
	 * (MEMBERSHIP_CHANGE_PENDING).
	 * @param openBookings the approved bookings of the group, maybe not booked yet
	 * @return the change settlement has to be asked about
	 * @throws DomainException NOT_A_MEMBER, NOT_AN_ADMIN, GROUP_ARCHIVED,
	 * GROUP_NOT_CLOSED, MEMBERSHIP_CHANGE_PENDING
	 */
	public MembershipChange requestArchive(UserId actingAdmin, Collection<UUID> openBookings, Instant now) {
		requireAdmin(actingAdmin);
		requireNotArchived();
		requireClosed();
		if (!changes.isEmpty()) {
			throw changePending();
		}
		return start(new MembershipChange(MembershipChangeType.ARCHIVE, null, actingAdmin, openBookings, now));
	}

	/** The change with this saga id, while settlement has not answered. */
	public Optional<MembershipChange> change(UUID changeId) {
		return changes.stream().filter(change -> change.id().equals(changeId)).findFirst();
	}

	/**
	 * Settlement confirmed the zero balance: the member leaves or is removed and stays
	 * visible in old expenses (R13), or the group is archived. R12 is checked once more,
	 * because somebody may have joined since the last admin asked to leave; then the
	 * change is refused with TRY_AGAIN.
	 * @return {@link MemberLeft}, {@link MemberRemoved}, {@link GroupArchived} or
	 * {@link MembershipChangeRefused}
	 */
	public MembershipChangeOutcome completeChange(MembershipChange change, Instant now) {
		if (change.change() == MembershipChangeType.ARCHIVE) {
			changes.remove(change);
			status = GroupStatus.ARCHIVED;
			return new GroupArchived(groupId(), change.requestedBy(), now);
		}
		Membership membership = targetMembership(change.member());
		if (leavesOthersWithoutAdmin(membership)) {
			return refuseChange(change, RefusalReason.TRY_AGAIN, now);
		}
		changes.remove(change);
		membership.leave();
		return change.change() == MembershipChangeType.LEAVE ? new MemberLeft(groupId(), change.member(), now)
				: new MemberRemoved(groupId(), change.member(), change.requestedBy(), now);
	}

	/**
	 * Settlement refused the change or did not answer in time: everything is as before,
	 * and who asked is told.
	 */
	public MembershipChangeRefused refuseChange(MembershipChange change, RefusalReason reason, Instant now) {
		changes.remove(change);
		if (change.change() != MembershipChangeType.ARCHIVE) {
			targetMembership(change.member()).stay();
		}
		return new MembershipChangeRefused(groupId(), change.requestedBy(), change.change(), reason, now);
	}

	/** Refuses every change that was started before {@code deadline}. */
	public List<MembershipChangeRefused> refuseChangesStartedBefore(Instant deadline, Instant now) {
		return List.copyOf(changes)
			.stream()
			.filter(change -> change.startedBefore(deadline))
			.map(change -> refuseChange(change, RefusalReason.TRY_AGAIN, now))
			.toList();
	}

	private MembershipChange start(MembershipChange change) {
		changes.add(change);
		return change;
	}

	/**
	 * R12: whether the group would have members but no admin without this person. People
	 * who are leaving count as remaining, because their change may still be refused, but
	 * not as admins.
	 */
	private boolean leavesOthersWithoutAdmin(Membership leaving) {
		List<Membership> others = currentMemberships().stream().filter(m -> m != leaving).toList();
		return !others.isEmpty() && others.stream().noneMatch(m -> m.isActiveMember() && m.role() == GroupRole.ADMIN);
	}

	/**
	 * An admin closes the group for settlement: expenses are frozen, settlement payments
	 * stay possible (J12, L1 to L4). Balances need not be 0 (L4). The checks run in this
	 * order: the caller is an admin (NOT_A_MEMBER, NOT_AN_ADMIN), the group is not
	 * archived (GROUP_ARCHIVED), it is OPEN (GROUP_NOT_OPEN).
	 * @return the {@link GroupClosedForSettlement} event
	 * @throws DomainException NOT_A_MEMBER, NOT_AN_ADMIN, GROUP_ARCHIVED, GROUP_NOT_OPEN
	 */
	public GroupClosedForSettlement closeForSettlement(UserId actingAdmin, Instant now) {
		requireAdmin(actingAdmin);
		requireNotArchived();
		if (status != GroupStatus.OPEN) {
			throw new DomainException(ErrorCode.GROUP_NOT_OPEN, "Only an open group can be closed");
		}
		status = GroupStatus.CLOSED_FOR_SETTLEMENT;
		return new GroupClosedForSettlement(groupId(), actingAdmin, now);
	}

	/**
	 * An admin reopens a group that is closed for settlement, so expenses can be recorded
	 * and corrected again (J12b, L1, L6). The checks run in this order: the caller is an
	 * admin (NOT_A_MEMBER, NOT_AN_ADMIN), the group is not archived (GROUP_ARCHIVED), it
	 * is closed (GROUP_NOT_CLOSED), no archive is being checked
	 * (MEMBERSHIP_CHANGE_PENDING): an expense could slip into a group that is about to be
	 * archived.
	 * @return the {@link GroupReopened} event
	 * @throws DomainException NOT_A_MEMBER, NOT_AN_ADMIN, GROUP_ARCHIVED,
	 * GROUP_NOT_CLOSED
	 */
	public GroupReopened reopenGroup(UserId actingAdmin, Instant now) {
		requireAdmin(actingAdmin);
		requireNotArchived();
		requireClosed();
		requireNotArchiving();
		status = GroupStatus.OPEN;
		return new GroupReopened(groupId(), actingAdmin, now);
	}

	/** An archived group is read-only (L6). */
	private void requireNotArchived() {
		if (status == GroupStatus.ARCHIVED) {
			throw new DomainException(ErrorCode.GROUP_ARCHIVED, "This group is archived and can no longer change");
		}
	}

	/** Whether it is being checked that the group may be archived. */
	public boolean isArchiving() {
		return changes.stream().anyMatch(change -> change.change() == MembershipChangeType.ARCHIVE);
	}

	private void requireNotArchiving() {
		if (isArchiving()) {
			throw changePending();
		}
	}

	private static void requireNoChangeFor(Membership membership) {
		if (!membership.isActiveMember()) {
			throw changePending();
		}
	}

	private static DomainException changePending() {
		return new DomainException(ErrorCode.MEMBERSHIP_CHANGE_PENDING,
				"A change is still being checked, try again shortly");
	}

	private void requireClosed() {
		if (status != GroupStatus.CLOSED_FOR_SETTLEMENT) {
			throw new DomainException(ErrorCode.GROUP_NOT_CLOSED, "The group is not closed for settlement");
		}
	}

	/**
	 * Only an OPEN group takes new members: closed and archived groups cannot be joined
	 * (J3).
	 */
	private void requireOpenForNewMembers() {
		if (status != GroupStatus.OPEN) {
			throw new DomainException(ErrorCode.GROUP_NOT_OPEN, "Only an open group takes new members");
		}
	}

	/**
	 * Turns an invitation down; nobody joins. The same checks as accepting, except that
	 * membership is irrelevant.
	 * @return the {@link InvitationDeclined} event, carrying who invited the user
	 * @throws DomainException INVITATION_NOT_FOUND, INVITATION_EXPIRED
	 */
	public InvitationDeclined declineInvitation(InvitationId invitationId, UserId user, Instant now) {
		Invitation invitation = invitation(invitationId);
		invitation.requireAnswerableBy(user, now);
		invitation.decline();
		return new InvitationDeclined(groupId(), invitation.id(), user, invitation.createdBy(), now);
	}

	/**
	 * Flips every stored PENDING invitation whose 7-day validity has passed to EXPIRED
	 * (R9). Idempotent; returns how many invitations changed status. Produces no event
	 * (the diagram draws none for expiry).
	 */
	public int expirePendingInvitations(Instant now) {
		int expired = 0;
		for (Invitation invitation : invitations) {
			if (invitation.expire(now)) {
				expired++;
			}
		}
		return expired;
	}

	/**
	 * The invitations of this group that are open for {@code user} at {@code now}: stored
	 * PENDING and not expired.
	 */
	public List<Invitation> pendingInvitationsFor(UserId user, Instant now) {
		return invitations.stream()
			.filter(i -> i.invitee().equals(user) && i.statusAt(now) == InvitationStatus.PENDING)
			.toList();
	}

	private Invitation invitation(InvitationId invitationId) {
		return invitations.stream()
			.filter(candidate -> candidate.id().equals(invitationId))
			.findFirst()
			.orElseThrow(() -> new DomainException(ErrorCode.INVITATION_NOT_FOUND, "Invitation not found"));
	}

	/** Whether the person belongs to the group; they may be leaving it. */
	public boolean hasMember(UserId user) {
		return currentMembership(user).isPresent();
	}

	/** Whether the person belongs to the group and is not leaving it. */
	public boolean hasActiveMember(UserId user) {
		return currentMembership(user).filter(Membership::isActiveMember).isPresent();
	}

	/** Whether the user is an active member with the role ADMIN. */
	public boolean hasActiveAdmin(UserId user) {
		return currentMembership(user).filter(m -> m.isActiveMember() && m.role() == GroupRole.ADMIN).isPresent();
	}

	/** The memberships of everybody who belongs to the group, also while they leave. */
	public List<Membership> currentMemberships() {
		return memberships.stream().filter(Membership::belongsToGroup).toList();
	}

	/** The memberships of people who left or were removed (R13). */
	public List<Membership> formerMemberships() {
		return memberships.stream().filter(m -> !m.belongsToGroup()).toList();
	}

	public GroupId groupId() {
		return new GroupId(id);
	}

	public GroupName name() {
		return new GroupName(name);
	}

	public GroupStatus status() {
		return status;
	}

	public Currency currency() {
		return Currency.getInstance(currency);
	}

	public List<Membership> memberships() {
		return List.copyOf(memberships);
	}

	public int memberCount() {
		return currentMemberships().size();
	}

}
