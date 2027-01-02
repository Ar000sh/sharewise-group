package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.Group;
import de.hsh.favs.sharewise.group.persistence.GroupRepository;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.Outbox;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Answers expense's question about recording, correcting or removing an expense with the
 * group's facts (messages.md: {@code group.check-expense} to
 * {@code expense.group-facts}). The library runs it in the transaction of the message's
 * claim, so a check is answered once.
 * <p>
 * The booking goes on the approval list until settlement has booked it or expense gives
 * it up. The group row is locked, so a leave at the same moment either finds the approval
 * or makes the person inactive in the answer.
 */
@Component
class CheckExpenseHandler implements MessageHandler {

	private final GroupRepository groups;

	private final ExpenseApprovalService approvals;

	private final Outbox outbox;

	CheckExpenseHandler(GroupRepository groups, ExpenseApprovalService approvals, Outbox outbox) {
		this.groups = groups;
		this.approvals = approvals;
		this.outbox = outbox;
	}

	@Override
	public String type() {
		return "group.check-expense";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body check = message.payload(Body.class);
		Set<UUID> involved = new LinkedHashSet<>(check.participants());
		involved.add(check.paidBy());
		Set<UUID> asked = new LinkedHashSet<>(involved);
		asked.add(check.actor());
		Optional<Group> group = groups.findByIdForUpdate(check.groupId());
		group.ifPresent(found -> approvals.approve(found.groupId(), check.bookingReference(), involved));
		outbox.command("expense", "expense.group-facts", 1,
				GroupFactsBody.of(check.groupId(), group, check.actor(), asked), message.correlationId());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, UUID bookingReference, UUID actor, UUID paidBy, List<UUID> participants) {
	}

}
