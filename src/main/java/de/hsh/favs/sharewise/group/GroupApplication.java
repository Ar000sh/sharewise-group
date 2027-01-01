package de.hsh.favs.sharewise.group;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The ShareWise group service: groups, their memberships and invitations, and the facts
 * about them that expense and settlement ask for.
 */
@SpringBootApplication
public class GroupApplication {

	public static void main(String[] args) {
		SpringApplication.run(GroupApplication.class, args);
	}

}
