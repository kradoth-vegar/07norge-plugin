package com.norge07;

import lombok.Data;

/**
 * A Discord user linked to an OSRS character, from GET /links.
 */
@Data
public class DiscordLink
{
	private String rsn;
	private String discordId;
	private String discordName;
	/** True when confirmed with /link (or set by staff); false or null when it only comes from an application. */
	private Boolean verified;
}
