package com.norge07;

import java.util.List;
import lombok.Data;

/**
 * JSON bodies exchanged with the rank API. See claude/rank-api-kontrakt.md.
 */
final class ApiResponses
{
	private ApiResponses()
	{
	}

	@Data
	static class Me
	{
		private String discordId;
		private String discordName;
		/** What this staff member may do (set under Tilgang in the bot's panel). Null from older bots. */
		private List<String> permissions;
	}

	@Data
	static class Pending
	{
		private String generatedAt;
		/** Changes whenever the list changes. Null from older bots. */
		private String version;
		/** From /pending/wait: false when the call only timed out. */
		private Boolean changed;
		private List<PendingRankUp> pending;
	}

	@Data
	static class Links
	{
		private List<DiscordLink> links;
	}

	@Data
	static class Completed
	{
		private final String applicationId;
		private final String rsn;
		private final String newRank;
		private final String performedByRsn;
		private final String observedAt;
		/** True when the rank was already given and nobody reported who gave it (sent after a delay). */
		private Boolean observedOnly;
	}

	@Data
	static class Error
	{
		private boolean ok;
		private String error;
		private String message;
		/** POST /chat only: false when no Discord channel is chosen for the chat log. */
		private Boolean enabled;
	}

	@Data
	static class NotInClan
	{
		private final String applicationId;
		private final String rsn;
		private final String clanName;
		private final String checkedByRsn;
		private final String checkedAt;
	}

	@Data
	static class Ranks
	{
		private String generatedAt;
		private List<StoredRank> ranks;
	}

	@Data
	static class Notes
	{
		private String generatedAt;
		private List<MemberNotes> notes;
	}

	/** Reply from POST /member/...: the member after the change (null when the bot no longer knows anything). */
	@Data
	static class MemberUpdate
	{
		private boolean ok;
		private MemberInfo member;
	}

	@Data
	static class Members
	{
		private String generatedAt;
		private List<MemberInfo> members;
	}

	@Data
	static class Dismiss
	{
		private final String applicationId;
		private final String rsn;
		private final String currentRank;
		private final String checkedByRsn;
	}

	@Data
	static class LastSeen
	{
		private final List<LastSeenEntry> seen;
	}

	@Data
	static class LastSeenEntry
	{
		private final String rsn;
		/** YYYY-MM-DD */
		private final String date;
	}

	/** Clan chat lines for the Discord chat log (POST /chat). */
	@Data
	static class LinkVerify
	{
		private final String code;
		private final String rsn;
		private final String checkedByRsn;
	}

	/** Clan chat lines for the Discord chat log (POST /chat). */
	@Data
	static class Chat
	{
		private final String clanName;
		private final String seenByRsn;
		private final List<ChatLine> messages;
	}

	@Data
	static class ChatLine
	{
		/** "chat" for a member's message, "broadcast" for clan broadcasts (drops, levels, joins ...). */
		private final String type;
		private final String name;
		private final String message;
		private final String at;
	}

	/** The last clan list a staff member's plugin saw in game (GET /roster). */
	@Data
	static class Roster
	{
		private String clanName;
		private String updatedAt;
		private PendingRankUp.DiscordUser updatedBy;
		private String seenByRsn;
		private List<RosterMember> members;
	}

	@Data
	static class RosterMember
	{
		private final String rsn;
		private final String rank;
		/** YYYY-MM-DD, or null */
		private final String joined;
	}

	@Data
	static class RosterUpload
	{
		private final String clanName;
		private final String seenByRsn;
		private final List<RosterMember> members;
	}

	@Data
	static class RankChanged
	{
		private final String rsn;
		private final String oldRank;
		private final String newRank;
		private final String performedByRsn;
		private final String observedByRsn;
		private final String detected;
		private final String observedAt;
	}

	@Data
	static class Restored
	{
		private final String rsn;
		private final String rank;
		private final String performedByRsn;
		private final String observedAt;
	}
}
