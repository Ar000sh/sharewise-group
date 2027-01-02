package de.hsh.favs.sharewise.group.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * A booking that expense gave up before its check arrived here. Kept for good: the check
 * may still come, days later from the dead-letter queue, and an approval nobody ever
 * books would block leaving for ever.
 */
@Entity
@Table(name = "rejected_bookings")
public class RejectedBooking {

	@Id
	@Column(name = "booking_reference")
	private UUID bookingReference;

	protected RejectedBooking() {
	}

	public RejectedBooking(UUID bookingReference) {
		this.bookingReference = bookingReference;
	}

}
