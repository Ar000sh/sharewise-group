package de.hsh.favs.sharewise.group.domain;

import de.hsh.favs.sharewise.group.api.GroupRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One person's place in one group: the role and whether they are still in. Part of the
 * {@link Group} aggregate, only created and changed through it.
 */
@Entity
@Table(name = "memberships")
public class Membership {

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private GroupRole role;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private MembershipStatus status;

	@Column(name = "joined_at", nullable = false)
	private Instant joinedAt;

	protected Membership() {
	}

	Membership(UserId userId, GroupRole role, Instant joinedAt) {
		this.id = UUID.randomUUID();
		this.userId = userId.value();
		this.role = role;
		this.status = MembershipStatus.ACTIVE;
		this.joinedAt = joinedAt;
	}

	void promoteToAdmin() {
		this.role = GroupRole.ADMIN;
	}

	/** Settlement is asked about the balance; the person still belongs to the group. */
	void startLeaving() {
		this.status = MembershipStatus.LEAVING;
	}

	/** The check refused: the person is an ordinary member again. */
	void stay() {
		this.status = MembershipStatus.ACTIVE;
	}

	/** The person is no longer in the group, but stays visible in old expenses (R13). */
	void leave() {
		this.status = MembershipStatus.FORMER_MEMBER;
	}

	/**
	 * A former member joins again through a new invitation: the same row becomes active
	 * with the invitation's role and the new join time (one membership per person and
	 * group, design 2026-11-28 M3).
	 */
	void rejoin(GroupRole role, Instant joinedAt) {
		this.status = MembershipStatus.ACTIVE;
		this.role = role;
		this.joinedAt = joinedAt;
	}

	public UserId userId() {
		return new UserId(userId);
	}

	public GroupRole role() {
		return role;
	}

	public MembershipStatus status() {
		return status;
	}

	public Instant joinedAt() {
		return joinedAt;
	}

	/** ACTIVE or LEAVING: the person sees the group and is told what happens in it. */
	public boolean belongsToGroup() {
		return status != MembershipStatus.FORMER_MEMBER;
	}

	/** The person may act in the group and take part in new expenses. */
	public boolean isActiveMember() {
		return status == MembershipStatus.ACTIVE;
	}

}
