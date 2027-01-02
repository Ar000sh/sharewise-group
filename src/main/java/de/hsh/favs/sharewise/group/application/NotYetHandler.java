package de.hsh.favs.sharewise.group.application;

import de.hsh.favs.sharewise.group.domain.GroupId;
import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * settlement's answer to {@code settlement.confirm-zero-balance} (messages.md): a booking
 * or a payment is still on its way: the change is refused for now. The correlation id
 * names the change.
 */
@Component
class NotYetHandler implements MessageHandler {

	private final MembershipChangeService changes;

	NotYetHandler(MembershipChangeService changes) {
		this.changes = changes;
	}

	@Override
	public String type() {
		return "group.not-yet";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		changes.notYet(new GroupId(body.groupId()), UUID.fromString(message.correlationId()), body.waitingFor());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, List<UUID> waitingFor) {
	}

}
