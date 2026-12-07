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
}
