package de.hsh.favs.sharewise.group;

import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Plays settlement in the saga: answers group's last
 * {@code settlement.confirm-zero-balance} about a group through the broker, with the
 * bodies of messages.md.
 */
public class SettlementAnswers {

	private final Messages messages;

	private final JdbcTemplate jdbc;

	public SettlementAnswers(Messages messages, JdbcTemplate jdbc) {
		this.messages = messages;
		this.jdbc = jdbc;
	}

	/** Every balance is 0: the change happens. */
	public void confirms(UUID group) {
		confirms(group, lastQuestion(group));
	}

	/** The same answer to one particular question, which may be an old one. */
	public void confirms(UUID group, String sagaId) {
		messages.command("group.zero-balance-confirmed", "{\"groupId\": \"%s\"}".formatted(group), sagaId);
	}

	public void saysNotZero(UUID group, AccountFixture person) {
		messages.command("group.balance-not-zero",
				"{\"groupId\": \"%s\", \"members\": [\"%s\"]}".formatted(group, person.id()), lastQuestion(group));
	}

	public void saysNotYet(UUID group, UUID... waitingFor) {
		messages.command("group.not-yet",
				"{\"groupId\": \"%s\", \"waitingFor\": [%s]}".formatted(group,
						Arrays.stream(waitingFor).map(id -> "\"" + id + "\"").collect(Collectors.joining(", "))),
				lastQuestion(group));
	}

	/** The saga id of the last question about this group. */
	public String lastQuestion(UUID group) {
		return jdbc.queryForObject("""
				SELECT correlation_id FROM outbox
				WHERE type = 'settlement.confirm-zero-balance' AND payload->>'groupId' = ?
				ORDER BY position DESC LIMIT 1""", String.class, group.toString());
	}

}
