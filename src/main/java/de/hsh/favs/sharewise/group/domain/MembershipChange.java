package de.hsh.favs.sharewise.group.domain;

import de.hsh.favs.sharewise.group.api.MembershipChangeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A leave, a removal or an archive that settlement is asked about: the state of the saga
 * between the question and its answer. Part of the {@link Group} aggregate; it is deleted
 * when the change ends, so a late or repeated answer finds nothing.
 */
@Entity
@Table(name = "membership_changes")
public class MembershipChange {

	@Id
	private UUID id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private MembershipChangeType change;

	/** Who leaves or is removed; null for an archive. */
	@Column(name = "member_id")
	private UUID memberId;

	@Column(name = "requested_by", nullable = false)
	private UUID requestedBy;

	/** The approved bookings settlement was asked about, maybe not booked there yet. */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "booking_references", nullable = false)
	private List<UUID> bookingReferences;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	protected MembershipChange() {
	}

	MembershipChange(MembershipChangeType change, UserId member, UserId requestedBy, Collection<UUID> bookingReferences,
			Instant startedAt) {
		this.id = UUID.randomUUID();
		this.change = change;
		this.memberId = member == null ? null : member.value();
		this.requestedBy = requestedBy.value();
		this.bookingReferences = List.copyOf(bookingReferences);
		this.startedAt = startedAt;
	}

	/** The saga id: settlement's answer carries it back as the correlation id. */
	public UUID id() {
		return id;
	}

	public MembershipChangeType change() {
		return change;
	}

	/** Who leaves or is removed; not for an archive. */
	public UserId member() {
		return new UserId(memberId);
	}

	UserId requestedBy() {
		return new UserId(requestedBy);
	}

	public List<UUID> bookingReferences() {
		return List.copyOf(bookingReferences);
	}

	boolean startedBefore(Instant instant) {
		return startedAt.isBefore(instant);
	}

}
