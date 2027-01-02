package de.hsh.favs.sharewise.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.Messages;
import de.hsh.favs.sharewise.group.ServiceIntegrationTest;
import de.hsh.favs.sharewise.group.SettlementAnswers;
import de.hsh.favs.sharewise.group.web.GroupRequests;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The answers to expense's and settlement's checks, asked through the broker with the
 * bodies of messages.md: the group reports facts, and the reply goes back to the service
 * that asked with its correlation id.
 */
@ServiceIntegrationTest
class GroupFactsTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RabbitTemplate rabbit;

	Messages messages;

	GroupRequests groups;

	AccountFixture alice = AccountFixture.signUp("Alice");

	AccountFixture bob = AccountFixture.signUp("Bob");

	AccountFixture carol = AccountFixture.signUp("Carol");

	@BeforeEach
	void setUp() {
		messages = new Messages(rabbit, jdbc);
		groups = new GroupRequests(mvc, json);
	}

	@Test
	void anExpenseCheckNamesTheAskedPeopleWhoAreActiveMembers() throws Exception {
		// given Carol is a stranger
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// when Bob records what Alice paid for the three of them
		JsonNode facts = checkExpense(group, bob, alice, bob, carol);

		// then
		assertThat(facts.propertyNames()).containsExactlyInAnyOrder("groupId", "groupStatus", "activeMembers",
				"actorIsAdmin");
		assertThat(facts.get("groupId").asString()).isEqualTo(group.toString());
		assertThat(facts.get("groupStatus").asString()).isEqualTo("OPEN");
		assertThat(facts.get("activeMembers")).extracting(JsonNode::asString)
			.containsExactlyInAnyOrder(alice.idString(), bob.idString());
		assertThat(facts.get("actorIsAdmin").asBoolean()).isFalse();
	}

	@Test
	void aPersonWhoLeftIsNoActiveMember() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);
		groups.leave(group, bob).andExpect(status().isAccepted());
		new SettlementAnswers(messages, jdbc).confirms(group);

		// when
		JsonNode facts = checkExpense(group, alice, alice, alice, bob);

		// then
		assertThat(facts.get("activeMembers")).extracting(JsonNode::asString).containsExactly(alice.idString());
		assertThat(facts.get("actorIsAdmin").asBoolean()).isTrue();
	}

	@Test
	void anUnknownGroupIsNotFoundAndHasNoMembers() {
		// when
		JsonNode facts = checkExpense(UUID.randomUUID(), alice, alice, alice);

		// then
		assertThat(facts.get("groupStatus").asString()).isEqualTo("NOT_FOUND");
		assertThat(facts.get("activeMembers")).isEmpty();
		assertThat(facts.get("actorIsAdmin").asBoolean()).isFalse();
	}

	@Test
	void aPaymentCheckIsAnsweredToSettlementWithTheSameFacts() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);
		groups.close(group, alice).andExpect(status().isOk());
		String paymentId = UUID.randomUUID().toString();

		// when Bob pays Carol, who is not in the group
		messages.command("group.check-payment", """
				{"groupId": "%s", "change": "PAYMENT", "actor": "%s", "fromDebtor": "%s", "toCreditor": "%s"}"""
			.formatted(group, bob.id(), bob.id(), carol.id()), paymentId);

		// then
		JsonNode facts = factsFor("settlement", paymentId);
		assertThat(facts.get("groupStatus").asString()).isEqualTo("CLOSED_FOR_SETTLEMENT");
		assertThat(facts.get("activeMembers")).extracting(JsonNode::asString).containsExactly(bob.idString());
		assertThat(facts.get("actorIsAdmin").asBoolean()).isFalse();
	}

	private JsonNode checkExpense(UUID group, AccountFixture actor, AccountFixture paidBy,
			AccountFixture... participants) {
		String reference = UUID.randomUUID().toString();
		messages.command("group.check-expense",
				"""
						{"groupId": "%s", "bookingReference": "%s", "change": "RECORD", "actor": "%s", "paidBy": "%s", "participants": [%s]}"""
					.formatted(group, reference, actor.id(), paidBy.id(),
							Stream.of(participants).map(p -> "\"" + p.id() + "\"").collect(Collectors.joining(", "))),
				reference);
		return factsFor("expense", reference);
	}

	private JsonNode factsFor(String service, String correlationId) {
		Map<String, Object> reply = messages.reply(service + ".group-facts", correlationId);
		assertThat(reply).containsEntry("exchange", "sharewise.commands").containsEntry("routing_key", service);
		return json.readTree((String) reply.get("payload"));
	}

}
