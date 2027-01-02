package de.hsh.favs.sharewise.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.group.Messages;
import de.hsh.favs.sharewise.group.ServiceIntegrationTest;
import de.hsh.favs.sharewise.group.SettlementAnswers;
import de.hsh.favs.sharewise.group.OutboxMessages;
import de.hsh.favs.sharewise.group.AccountFixture;
import de.hsh.favs.sharewise.group.web.GroupRequests;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What group sends to the services for each change: exactly the bodies of messages.md
 * (docs/specs/2026-12-20-microservices-tooling).
 */
@ServiceIntegrationTest
class GroupOutboxTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JsonMapper json;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RabbitTemplate rabbit;

	OutboxMessages outbox;

	SettlementAnswers settlement;

	GroupRequests groups;

	AccountFixture alice;

	AccountFixture bob;

	@BeforeEach
	void setUp() throws Exception {
		outbox = new OutboxMessages(jdbc, json);
		settlement = new SettlementAnswers(new Messages(rabbit, jdbc), jdbc);
		groups = new GroupRequests(mvc, json);
		alice = AccountFixture.signUp("Alice");
		bob = AccountFixture.signUp("Bob");
	}

	@Test
	void aNewGroupNamesItselfAndItsCreatorBeforeTheCreatorJoins() throws Exception {
		// when
		UUID group = groups.createGroup(alice, "Mallorca 2027");

		// then
		JsonNode body = outbox.only("group.created", group, "groupId", "groupName", "creator");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get("creator").asString()).isEqualTo(alice.idString());
		assertThat(jdbc.queryForList("SELECT type FROM outbox WHERE payload->>'groupId' = ? ORDER BY position",
				String.class, group.toString()))
			.containsExactly("group.created", "group.member-joined");
	}

	@Test
	void anInvitationSendsNothing() throws Exception {
		// given
		UUID group = groups.createGroup(alice, "Mallorca 2027");

		// when
		groups.invite(group, alice, bob);

		// then nobody receives group.member-invited, so it is not sent (messages.md)
		assertThat(outbox.of("group.member-invited", group)).isEmpty();
	}

	@Test
	void theCreatorsJoinHasNoInviterAndAnInvitedJoinHasOne() throws Exception {
		// when
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// then
		List<JsonNode> joins = outbox.of("group.member-joined", group);
		assertThat(joins).hasSize(2).allSatisfy(join -> {
			assertThat(join.propertyNames()).containsExactlyInAnyOrder("groupId", "groupName", "userId", "role",
					"invitedBy");
			assertThat(join.get("groupName").asString()).isEqualTo("Mallorca 2027");
		});
		assertThat(joins.get(0).get("userId").asString()).isEqualTo(alice.idString());
		assertThat(joins.get(0).get("role").asString()).isEqualTo("ADMIN");
		assertThat(joins.get(0).get("invitedBy").isNull()).isTrue();
		assertThat(joins.get(1).get("userId").asString()).isEqualTo(bob.idString());
		assertThat(joins.get(1).get("role").asString()).isEqualTo("MEMBER");
		assertThat(joins.get(1).get("invitedBy").asString()).isEqualTo(alice.idString());
	}

	@Test
	void aDeclineNamesTheInvitationAndBothPeople() throws Exception {
		// given
		UUID group = groups.createGroup(alice, "Mallorca 2027");
		UUID invitation = groups.invite(group, alice, bob);

		// when
		groups.decline(invitation, bob).andExpect(status().isNoContent());

		// then
		JsonNode body = outbox.only("group.invitation-declined", group, "groupId", "groupName", "invitationId",
				"invitee", "invitedBy");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get("invitationId").asString()).isEqualTo(invitation.toString());
		assertThat(body.get("invitee").asString()).isEqualTo(bob.idString());
		assertThat(body.get("invitedBy").asString()).isEqualTo(alice.idString());
	}

	@Test
	void aPromotionNamesThePromotedAndThePromoter() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// when
		groups.promote(group, alice, bob).andExpect(status().isOk());

		// then
		JsonNode body = outbox.only("group.member-promoted", group, "groupId", "groupName", "userId", "promotedBy");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get("userId").asString()).isEqualTo(bob.idString());
		assertThat(body.get("promotedBy").asString()).isEqualTo(alice.idString());
	}

	@Test
	void aRemovalNamesTheRemovedAndTheAdmin() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// when
		groups.remove(group, alice, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then
		JsonNode body = outbox.only("group.member-removed", group, "groupId", "groupName", "userId", "removedBy");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get("userId").asString()).isEqualTo(bob.idString());
		assertThat(body.get("removedBy").asString()).isEqualTo(alice.idString());
	}

	@Test
	void leavingNamesThePersonWhoLeft() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// when
		groups.leave(group, bob).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then
		JsonNode body = outbox.only("group.member-left", group, "groupId", "groupName", "userId");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get("userId").asString()).isEqualTo(bob.idString());
	}

	@Test
	void closingReopeningAndArchivingListEveryActiveMemberIncludingTheAdmin() throws Exception {
		// given Carol was a member and has left
		AccountFixture carol = AccountFixture.signUp("Carol");
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob, carol);
		groups.leave(group, carol).andExpect(status().isAccepted());
		settlement.confirms(group);

		// when
		groups.close(group, alice).andExpect(status().isOk());
		groups.reopen(group, alice).andExpect(status().isOk());
		groups.close(group, alice).andExpect(status().isOk());
		groups.archive(group, alice).andExpect(status().isAccepted());
		settlement.confirms(group);

		// then
		assertThat(outbox.of("group.closed-for-settlement", group)).hasSize(2)
			.allSatisfy(body -> isAboutBothMembers(body, "closedBy"));
		assertThat(outbox.of("group.reopened", group)).singleElement()
			.satisfies(body -> isAboutBothMembers(body, "reopenedBy"));
		assertThat(outbox.of("group.archived", group)).singleElement()
			.satisfies(body -> isAboutBothMembers(body, "archivedBy"));
	}

	@Test
	void aRefusedCloseSendsNothing() throws Exception {
		// given
		UUID group = groups.groupWith(alice, "Mallorca 2027", bob);

		// when Bob, who is no admin, tries
		groups.close(group, bob).andExpect(status().isForbidden());

		// then
		assertThat(outbox.of("group.closed-for-settlement", group)).isEmpty();
	}

	private void isAboutBothMembers(JsonNode body, String actorField) {
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("groupId", "groupName", actorField, "activeMembers");
		assertThat(body.get("groupName").asString()).isEqualTo("Mallorca 2027");
		assertThat(body.get(actorField).asString()).isEqualTo(alice.idString());
		assertThat(body.get("activeMembers").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder(alice.idString(), bob.idString());
	}

}
