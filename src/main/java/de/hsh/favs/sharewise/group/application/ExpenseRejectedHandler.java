package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * {@code expense.rejected} (messages.md): a booking was given up, by a rule or because
 * the check took too long, so it leaves the approval list.
 */
@Component
class ExpenseRejectedHandler implements MessageHandler {

	private final ExpenseApprovalService approvals;

	ExpenseRejectedHandler(ExpenseApprovalService approvals) {
		this.approvals = approvals;
	}

	@Override
	public String type() {
		return "expense.rejected";
	}

	@Override
	public void handle(IncomingMessage message) {
		approvals.reject(message.payload(Body.class).bookingReference());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID bookingReference) {
	}

}
