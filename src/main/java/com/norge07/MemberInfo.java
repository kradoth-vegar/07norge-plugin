package com.norge07;

import java.util.List;
import lombok.Data;

/**
 * Everything the bot knows about one member, from GET /members.
 */
@Data
public class MemberInfo
{
	private String rsn;
	private String discordId;
	private String discordName;
	/** True when the link is confirmed with /link (or set by staff); false when it only comes from a rank-up application. */
	private Boolean discordVerified;
	/** The rank saved in the bot (null if none). */
	private String rank;
	private String rankSource;
	private String rankUpdatedAt;
	/** Link to the member's entry on the clan's 07Modge Discord server, set with /medlem modge. */
	private String channelUrl;
	/** Last date the member was seen in game (YYYY-MM-DD), collected by the plugin. */
	private String lastSeen;
	private List<MemberNotes.Note> notes;
	/** Earlier OSRS names, newest first (from Wise Old Man or /rename). */
	private List<String> previousNames;
}
