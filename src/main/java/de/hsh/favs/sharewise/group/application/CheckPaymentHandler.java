package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.persistence.GroupRepository;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.Outbox;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Answers settlement's question about a payment or a waiver with the group's facts
 * (messages.md: {@code group.check-payment} to {@code settlement.group-facts}). The
 * library runs it in the transaction of the message's claim, so a check is answered once.
 */
@Component
class CheckPaymentHandler implements MessageHandler {

	private final GroupRepository groups;

	private final Outbox outbox;

	CheckPaymentHandler(GroupRepository groups, Outbox outbox) {
		this.groups = groups;
		this.outbox = outbox;
	}

	@Override
	public String type() {
		return "group.check-payment";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body check = message.payload(Body.class);
		outbox.command("settlement", "settlement.group-facts", 1,
				GroupFactsBody.of(check.groupId(), groups.findById(check.groupId()), check.actor(),
						List.of(check.actor(), check.fromDebtor(), check.toCreditor())),
				message.correlationId());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, UUID actor, UUID fromDebtor, UUID toCreditor) {
	}

}
