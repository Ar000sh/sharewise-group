package de.hsh.favs.sharewise.group;

import de.hsh.favs.sharewise.group.domain.UserId;
import java.util.UUID;

/**
 * A person for tests: a user id and the token {@link TestTokens} signs for it. The
 * service has no accounts, so "signing up" is only a new id. {@link #alice()} and the
 * others have the fixed ids of the contract's examples, enough for unit tests.
 */
public record AccountFixture(String name, UUID id) {

	public static AccountFixture alice() {
		return new AccountFixture("Alice", seededId(1));
	}

	public static AccountFixture bob() {
		return new AccountFixture("Bob", seededId(2));
	}

	public static AccountFixture carol() {
		return new AccountFixture("Carol", seededId(3));
	}

	public static AccountFixture david() {
		return new AccountFixture("David", seededId(4));
	}

	/** The late joiner of the Mallorca example (R10). */
	public static AccountFixture eve() {
		return new AccountFixture("Eve", seededId(5));
	}

	/** A new person nobody else uses, signed in. */
	public static AccountFixture signUp(String name) {
		return new AccountFixture(name, UUID.randomUUID());
	}

	public String idString() {
		return id.toString();
	}

	public UserId userId() {
		return new UserId(id);
	}

	/** The {@code Authorization} header value. */
	public String bearer() {
		return TestTokens.bearer(userId());
	}

	private static UUID seededId(int n) {
		return UUID.fromString("aaaaaaaa-0000-0000-0000-%012d".formatted(n));
	}

}
