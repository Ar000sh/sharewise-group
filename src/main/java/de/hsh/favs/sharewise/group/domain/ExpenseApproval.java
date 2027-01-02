package de.hsh.favs.sharewise.group.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One line of the approval list: a booking whose {@code group.check-expense} was answered
 * and that settlement may not have booked yet. While it is open, the balance of the
 * people involved is not final.
 */
@Entity
@Table(name = "expense_approvals")
public class ExpenseApproval {

	@Id
	@Column(name = "booking_reference")
	private UUID bookingReference;

	@Column(name = "group_id", nullable = false)
	private UUID groupId;

	/** The payer and the participants. */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(nullable = false)
	private List<UUID> people;

	protected ExpenseApproval() {
	}

	public ExpenseApproval(UUID bookingReference, GroupId groupId, Collection<UUID> people) {
		this.bookingReference = bookingReference;
		this.groupId = groupId.value();
		this.people = List.copyOf(people);
	}

}
