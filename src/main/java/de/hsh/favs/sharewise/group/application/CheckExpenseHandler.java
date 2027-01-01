package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.persistence.GroupRepository;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.Outbox;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Answers expense's question about recording, correcting or removing an expense with the
 * group's facts (messages.md: {@code group.check-expense} to
 * {@code expense.group-facts}). The library runs it in the transaction of the message's
 * claim, so a check is answered once.
 */
@Component
class CheckExpenseHandler implements MessageHandler {

	private final GroupRepository groups;

	private final Outbox outbox;

	CheckExpenseHandler(GroupRepository groups, Outbox outbox) {
		this.groups = groups;
		this.outbox = outbox;
	}

	@Override
	public String type() {
		return "group.check-expense";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body check = message.payload(Body.class);
		List<UUID> asked = new ArrayList<>(List.of(check.actor(), check.paidBy()));
		asked.addAll(check.participants());
		outbox.command("expense", "expense.group-facts", 1,
				GroupFactsBody.of(check.groupId(), groups.findById(check.groupId()), check.actor(), asked),
				message.correlationId());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, UUID actor, UUID paidBy, List<UUID> participants) {
	}

}
