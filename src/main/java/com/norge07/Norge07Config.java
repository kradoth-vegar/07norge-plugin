package com.norge07;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(Norge07Config.GROUP)
public interface Norge07Config extends Config
{
	String GROUP = "07norge";
	String DEFAULT_API_URL = "https://discbot.vegarvedaa.no/api/v1";

	@ConfigSection(
		name = "Connection",
		description = "Connection to the clan's Discord bot",
		position = 0
	)
	String connectionSection = "connection";

	@ConfigSection(
		name = "Display",
		description = "How members and ranks are highlighted",
		position = 1
	)
	String displaySection = "display";

	@ConfigItem(
		keyName = "useApi",
		name = "Connect to clan bot",
		description = "Fetch approved rank-ups from the clan's Discord bot and report completed rank changes",
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		section = connectionSection,
		position = 0
	)
	default boolean useApi()
	{
		return false;
	}

	@ConfigItem(
		keyName = "apiUrl",
		name = "API URL",
		description = "Base URL of the bot's rank API",
		section = connectionSection,
		position = 1
	)
	default String apiUrl()
	{
		return DEFAULT_API_URL;
	}

	@ConfigItem(
		keyName = "token",
		name = "Token",
		description = "Your personal key from /plugin-token hent in Discord (starts with kb_)",
		secret = true,
		section = connectionSection,
		position = 2
	)
	default String token()
	{
		return "";
	}

	@Range(min = 15, max = 600)
	@Units(Units.SECONDS)
	@ConfigItem(
		keyName = "refreshSeconds",
		name = "Refresh interval",
		description = "How often the list of approved rank-ups is fetched",
		section = connectionSection,
		position = 3
	)
	default int refreshSeconds()
	{
		return 60;
	}

	@ConfigItem(
		keyName = "reportCompletions",
		name = "Report completed rank-ups",
		description = "Tell the bot when you give a member the approved rank, so the application is closed in Discord",
		section = connectionSection,
		position = 4
	)
	default boolean reportCompletions()
	{
		return true;
	}

	@ConfigItem(
		keyName = "reportNotInClan",
		name = "Reject non-members",
		description = "Tell the bot when an approved applicant is not in the clan, so the application is rejected and they are asked to join first",
		section = connectionSection,
		position = 5
	)
	default boolean reportNotInClan()
	{
		return true;
	}

	@ConfigItem(
		keyName = "clanName",
		name = "Clan name",
		description = "Members are only checked when you are logged in to this clan. Leave empty to turn the check off.",
		section = connectionSection,
		position = 6
	)
	default String clanName()
	{
		return "07Norge";
	}

	@ConfigItem(
		keyName = "ignoredRanks",
		name = "Ignored ranks",
		description = "Members who already have one of these ranks (comma-separated) are removed from the list and never highlighted",
		section = connectionSection,
		position = 7
	)
	default String ignoredRanks()
	{
		return "Owner, Deputy Owner, General, Colonel, Administrator";
	}

	@ConfigItem(
		keyName = "trackRanks",
		name = "Track rank changes",
		description = "Report manual rank changes to the bot so it remembers each member's rank, and show members who rejoined and should get their saved rank back",
		section = connectionSection,
		position = 8
	)
	default boolean trackRanks()
	{
		return true;
	}

	@ConfigItem(
		keyName = "logClanChat",
		name = "Send clan chat to Discord",
		description = "Send the clan chat (and clan broadcasts) to the bot, which posts it in the Discord channel chosen with /chatlogg. Nothing is posted until a channel is chosen.",
		section = connectionSection,
		position = 9
	)
	default boolean logClanChat()
	{
		return false;
	}

	@ConfigItem(
		keyName = "highlightMembers",
		name = "Highlight members",
		description = "Highlight members with the wrong rank in the clan member list",
		section = displaySection,
		position = 0
	)
	default boolean highlightMembers()
	{
		return true;
	}

	@ConfigItem(
		keyName = "highlightDropdown",
		name = "Highlight correct rank",
		description = "Highlight the approved rank in the rank menu when you change a member's rank",
		section = displaySection,
		position = 1
	)
	default boolean highlightDropdown()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showTooltip",
		name = "Discord tooltip",
		description = "Show the linked Discord user and who approved the rank-up when hovering a member",
		section = displaySection,
		position = 2
	)
	default boolean showTooltip()
	{
		return true;
	}

	@Alpha
	@ConfigItem(
		keyName = "wrongRankColor",
		name = "Wrong rank colour",
		description = "Colour for members who should get a new rank",
		section = displaySection,
		position = 3
	)
	default Color wrongRankColor()
	{
		return new Color(255, 170, 30, 255);
	}

	@Alpha
	@ConfigItem(
		keyName = "correctRankColor",
		name = "Correct rank colour",
		description = "Colour for the approved rank in the rank menu",
		section = displaySection,
		position = 4
	)
	default Color correctRankColor()
	{
		return new Color(60, 220, 90, 255);
	}

	@ConfigItem(
		keyName = "showNotes",
		name = "Show notes",
		description = "Show a note icon next to members with staff notes (/notat in Discord), and the notes in the tooltip",
		section = displaySection,
		position = 5
	)
	default boolean showNotes()
	{
		return true;
	}

	@ConfigItem(
		keyName = "highlightInactive",
		name = "Highlight inactive",
		description = "When the member list shows the Last seen column, highlight members who have not been seen for a while",
		section = displaySection,
		position = 6
	)
	default boolean highlightInactive()
	{
		return true;
	}

	@Range(min = 1, max = 365)
	@Units(" days")
	@ConfigItem(
		keyName = "inactiveDays",
		name = "Inactive after",
		description = "Members last seen this many days ago or more are highlighted",
		section = displaySection,
		position = 7
	)
	default int inactiveDays()
	{
		return 30;
	}

	@Alpha
	@ConfigItem(
		keyName = "inactiveColor",
		name = "Inactive colour",
		description = "Colour for inactive members",
		section = displaySection,
		position = 8
	)
	default Color inactiveColor()
	{
		return new Color(255, 225, 40, 255);
	}
}
