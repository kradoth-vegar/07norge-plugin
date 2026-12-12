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

	@ConfigSection(
		name = "Notifications",
		description = "Messages in the chat box",
		position = 2
	)
	String notificationSection = "notifications";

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
		return new Color(60, 220, 90, 255);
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

	@ConfigItem(
		keyName = "announceRankUps",
		name = "Announce approved rank ups",
		description = "Show a message in the chat box when a rank up is approved in Discord and is waiting to be given in game",
		section = notificationSection,
		position = 0
	)
	default boolean announceRankUps()
	{
		return true;
	}

	@ConfigItem(
		keyName = "announceColor",
		name = "Message colour",
		description = "Colour of the rank up messages in the chat box",
		section = notificationSection,
		position = 1
	)
	default Color announceColor()
	{
		return new Color(255, 144, 0);
	}
}
