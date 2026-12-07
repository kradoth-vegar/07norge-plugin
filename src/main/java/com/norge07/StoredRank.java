package com.norge07;

import lombok.Data;

/**
 * The last rank a member is known to have had in game, from GET /ranks.
 */
@Data
public class StoredRank
{
	private String rsn;
	private String rank;
	/** "rankup", "manual" or "command". */
	private String source;
	/** When the rank was last set (ISO 8601). */
	private String updatedAt;
	private String discordId;
	private String discordName;
	private PendingRankUp.DiscordUser updatedBy;
}
