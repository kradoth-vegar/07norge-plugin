package com.norge07;

import lombok.Data;

/**
 * An approved rank-up application from GET /pending.
 */
@Data
public class PendingRankUp
{
	private String applicationId;
	private String rsn;
	private String targetRank;
	private String discordId;
	private String discordName;
	private DiscordUser approvedBy;
	private String approvedAt;
	/**
	 * True for a member who rejoined the clan and should get their saved rank
	 * back (built from GET /ranks, not an application). Not part of the JSON.
	 */
	private transient boolean restore;

	@Data
	public static class DiscordUser
	{
		private String discordId;
		private String discordName;
	}
}
