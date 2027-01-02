package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.ExpenseApproval;
import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.group.domain.RejectedBooking;
import de.hsh.favs.sharewise.group.persistence.ExpenseApprovalRepository;
import de.hsh.favs.sharewise.group.persistence.RejectedBookingRepository;
import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The approval list: which bookings group has answered a check for and settlement may not
 * have booked yet. Whoever is involved in one cannot leave yet, because their balance is
 * not final.
 */
@Service
public class ExpenseApprovalService {

	private final ExpenseApprovalRepository approvals;

	private final RejectedBookingRepository rejected;

	ExpenseApprovalService(ExpenseApprovalRepository approvals, RejectedBookingRepository rejected) {
		this.approvals = approvals;
		this.rejected = rejected;
	}

	/**
	 * Adds a booking to the list, unless expense has given it up already. The caller
	 * holds the group's lock: otherwise the approval could be written just after a leave
	 * has collected its list, and the person would leave with an expense on its way.
	 * @param people the payer and the participants
	 */
	@Transactional
	public void approve(GroupId groupId, UUID bookingReference, Collection<UUID> people) {
		if (!rejected.existsById(bookingReference)) {
			approvals.save(new ExpenseApproval(bookingReference, groupId, people));
		}
	}

	/**
	 * expense gave the booking up: nobody will ever book it. When its check has not
	 * arrived yet, the reference is remembered, so the check adds nothing.
	 */
	@Transactional
	public void reject(UUID bookingReference) {
		if (approvals.existsById(bookingReference)) {
			approvals.deleteById(bookingReference);
		}
		else {
			rejected.save(new RejectedBooking(bookingReference));
		}
	}

}
