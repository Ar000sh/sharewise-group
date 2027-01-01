package de.hsh.favs.sharewise.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.Messages;
import de.hsh.favs.sharewise.group.ServiceIntegrationTest;
import de.hsh.favs.sharewise.group.web.GroupRequests;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.MessagingProperties;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * Leaving, removing and archiving follow the balance settlement reported last (R11, L4),
 * told through the broker with the transitional message of messages.md.
 */
@ServiceIntegrationTest
class BalanceStatusTest {

	static final Instant EARLIER = Instant.parse("2027-06-01T10:00:00Z");

	static final Instant LATER = EARLIER.plusSeconds(60);

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	List<MessageHandler> handlers;

	@Autowired
	MessagingProperties messaging;

	Messages messages;

	GroupRequests groups;

	AccountFixture alice = AccountFixture.signUp("Alice");

	AccountFixture bob = AccountFixture.signUp("Bob");

	UUID group;

	@BeforeEach
	void setUp() throws Exception {
		messages = new Messages(rabbit, jdbc);
		groups = new GroupRequests(mvc, json);
		group = groups.groupWith(alice, "Mallorca 2027", bob);
	}

	@Test
	void whoOwesMoneyCanLeaveOnlyAfterTheBalanceIsZeroAgain() throws Exception {
		// given
		balance(bob, false, EARLIER);
		groups.leave(group, bob)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));
		groups.remove(group, alice, bob)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));

		// when
		balance(bob, true, LATER);

		// then
		groups.leave(group, bob).andExpect(status().isNoContent());
	}

	@Test
	void anOlderReportThatArrivesLateChangesNothing() throws Exception {
		// given
		balance(bob, false, LATER);

		// when
		balance(bob, true, EARLIER);

		// then
		groups.leave(group, bob).andExpect(status().isConflict());
	}

	@Test
	void aClosedGroupIsArchivedOnlyAtZeroAndNeverByItself() throws Exception {
		// given
		balance(bob, false, EARLIER);
		groups.close(group, alice).andExpect(status().isOk());
		groups.archive(group, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));

		// when
		balance(bob, true, LATER);

		// then an admin has to archive (L5)
		groups.detail(group, alice).andExpect(jsonPath("$.status").value("CLOSED_FOR_SETTLEMENT"));
		groups.archive(group, alice).andExpect(status().isOk());
	}

	@Test
	void everyReceivedTypeHasOneHandler() {
		// a type in consumes without a handler fills the dead-letter queue, a handler
		// whose type is missing there is never called; commands need no entry
		assertThat(handlers).extracting(MessageHandler::type)
			.containsExactlyInAnyOrderElementsOf(Stream
				.concat(messaging.consumes().stream(), Stream.of("group.check-expense", "group.check-payment"))
				.toList());
	}

	private void balance(AccountFixture person, boolean zero, Instant occurredAt) {
		messages.event("settlement.member-balance-status-changed", """
				{"groupId": "%s", "userId": "%s", "hasZeroBalance": %s}""".formatted(group, person.id(), zero),
				occurredAt);
	}

}
