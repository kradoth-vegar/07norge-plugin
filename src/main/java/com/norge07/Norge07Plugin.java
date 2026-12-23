package com.norge07;

import lombok.extern.slf4j.Slf4j;
import com.google.inject.Provides;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.ChatLineBuffer;
import net.runelite.api.ChatMessageType;
import net.runelite.api.MessageNode;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.IndexedSprite;
import net.runelite.api.Player;
import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanChannel;
import net.runelite.api.clan.ClanChannelMember;
import net.runelite.api.clan.ClanRank;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.clan.ClanTitle;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ColorUtil;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;

@Slf4j
@PluginDescriptor(
	name = "07Norge Staff",
	description = "Clan staff tools for 07Norge",
	tags = {"clan", "rank", "discord", "07norge"}
)
public class Norge07Plugin extends Plugin
{
	/** How long after you click a member a rank change counts as made by you. */
	private static final long SELECTION_WINDOW_MS = 60_000;
	/** How long an approved rank must already be given in game before we close the application without knowing who gave it. */
	private static final long OBSERVED_REPORT_DELAY_MS = 2 * 60_000;
	/** Wait before retrying a report that failed because of the network or a server error. */
	private static final long REPORT_RETRY_MS = 30_000;
	/** Minimum time between extra refreshes when the member list is opened. */
	private static final long OPEN_REFRESH_THROTTLE_MS = 10_000;
	/** Discord links change rarely; refresh them less often than pending rank-ups. */
	private static final long LINKS_REFRESH_MS = 5 * 60_000;
	/**
	 * How long an approved application must have been waiting, and the member
	 * missing from the clan, before it is reported as "not in the clan". Gives
	 * someone who was just let into the clan time to show up in the member list.
	 */
	private static final long NOT_IN_CLAN_GRACE_MS = 5 * 60_000;

	/** Report ids for rank-changed / restored start with these; they are kept for the whole session. */
	private static final String RANK_CHANGED_PREFIX = "rc:";
	private static final String RESTORED_PREFIX = "rs:";
	private static final String NOT_IN_CLAN_PREFIX = "nic:";
	private static final String DISMISS_PREFIX = "ds:";
	/** Read the Last seen column and the clan chat member list this often (in game ticks). */
	private static final int LAST_SEEN_EVERY_TICKS = 5;
	private static final int MAX_LAST_SEEN_PER_REPORT = 2000;
	/** Send the clan list to the bot at most this often when it changes. */
	private static final long ROSTER_SEND_INTERVAL_MS = 2 * 60_000;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private Norge07Config config;

	@Inject
	private RankApiClient api;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private MemberListOverlay overlay;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ScheduledExecutorService executor;

	private Norge07Panel panel;
	private NavigationButton navButton;
	private ScheduledFuture<?> refreshTask;
	/**
	 * Live updates: while connected, a /pending/wait call is always open, so rank-ups approved in Discord
	 * or given by another staff member show for everyone within a few seconds instead of after the next refresh.
	 */
	private static final long LIVE_RETRY_MS = 30_000;
	private volatile int liveGeneration;
	private volatile okhttp3.Call liveCall;
	private volatile ScheduledFuture<?> liveRetryTask;
	/** Version of the pending list last received, so the bot only answers /pending/wait when it changes. */
	private volatile String pendingVersion;
	private ScheduledFuture<?> chatTask;
	/** The delayed "new rank ups" message, if one is waiting to be shown. */
	private ScheduledFuture<?> announceTask;
	/** Removes the reminder left in the chat from the last session, shortly after login. */
	private ScheduledFuture<?> cleanupTask;
	private static final String ANNOUNCE_TEXT = "Nye rank ups venter";
	/** When this client last showed the reminder; a copy seen later is an old one put back in the chat. */
	private volatile long announceShownAt;
	/** True when new approved applications have been seen but not yet announced in the chat box. */
	private volatile boolean announcePending;
	/** True from the login screen until the player is in game again (not set by world hops or loading). */
	private boolean freshLogin = true;
	/** Clan chat lines waiting to be sent to the bot. */
	private final ConcurrentLinkedQueue<ApiResponses.ChatLine> chatQueue = new ConcurrentLinkedQueue<>();
	/** While no Discord channel is chosen, the bot says so and we wait before sending again. */
	private volatile long chatPausedUntil;
	private static final int MAX_CHAT_QUEUE = 500;
	private static final int MAX_CHAT_PER_REPORT = 100;
	private static final long CHAT_PAUSE_MS = 5 * 60_000L;
	/** "!link 123456" typed in clan chat by a member who ran /link in Discord. */
	private static final java.util.regex.Pattern LINK_CODE = java.util.regex.Pattern.compile("^!link\\s+(\\d{6})$",
		java.util.regex.Pattern.CASE_INSENSITIVE);
	/** /link codes this client has already sent, so each is only sent once. */
	private final Set<String> linkCodesSent = ConcurrentHashMap.newKeySet();

	/** Pending rank-ups keyed by {@link Names#key(String)} of the RSN. */
	private volatile Map<String, PendingRankUp> pendingByKey = Collections.emptyMap();
	/** Members who rejoined and should get their saved rank back, keyed like {@link #pendingByKey}. */
	private volatile Map<String, PendingRankUp> restoreByKey = Collections.emptyMap();
	/** Saved ranks from GET /ranks. */
	private volatile Map<String, StoredRank> storedByKey = Collections.emptyMap();
	/** Discord links keyed by {@link Names#key(String)} of the RSN. */
	private volatile Map<String, DiscordLink> linksByKey = Collections.emptyMap();
	/** Staff notes keyed by {@link Names#key(String)} of the RSN. */
	private volatile Map<String, MemberNotes> notesByKey = Collections.emptyMap();
	/** Everything the bot knows per member (GET /members), keyed like the others. */
	private volatile Map<String, MemberInfo> membersInfoByKey = Collections.emptyMap();
	private MemberEditDialog editDialog;
	/** Display name of every clan member right now, keyed like the others. Empty when logged out. */
	private volatile Map<String, String> clanNamesByKey = Collections.emptyMap();
	/**
	 * Set while the logged-in account is not in 07Norge: the other clan's name, or "" when it has no clan.
	 * Everything in the plugin is then turned off for that account. Null otherwise (and when logged out).
	 */
	private volatile String otherClan;
	private int noClanTicks;
	/** Game ticks logged in without clan settings before the account counts as not being in a clan. */
	private static final int NO_CLAN_TICKS = 10;
	/** Last seen dates collected by this client: key → {name, YYYY-MM-DD}. */
	private final Map<String, String[]> lastSeenLocal = new ConcurrentHashMap<>();
	/** The last seen date the bot has accepted for each member, so it is not sent again. */
	private final Map<String, String> lastSeenSent = new ConcurrentHashMap<>();
	/** Clan members who are in the clan chat right now (online). */
	private volatile Set<String> onlineKeys = Collections.emptySet();
	private int tickCount;
	/** The clan list as last seen in game by this client, waiting to be sent to the bot. */
	private volatile List<ApiResponses.RosterMember> rosterSnapshot;
	private volatile boolean rosterDirty;
	private volatile long lastRosterSent;
	/** The last clan list any staff member's plugin sent to the bot. Shown when logged out. */
	private volatile ApiResponses.Roster savedRoster;
	/** Current in-game rank title of every clan member (null value = no title). */
	private volatile Map<String, String> currentTitleByKey = Collections.emptyMap();
	/** Clan members as of the previous tick, used to see rank changes as they happen. */
	private Map<String, MemberState> lastMembers;

	private final Set<String> reportsInFlight = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> reportRetryAt = new ConcurrentHashMap<>();
	private final Set<String> reportsFailed = ConcurrentHashMap.newKeySet();
	/** Applications already announced in the chat box this session. */
	private final Set<String> announcedRankUps = ConcurrentHashMap.newKeySet();
	private static final int ANNOUNCE_DELAY_SECONDS = 10;
	/** Index of the Norwegian flag among the chat icons, or -1 before it is added. */
	private int chatIconIndex = -1;
	/** When each pending member was first seen missing from the clan (key → millis). */
	private final Map<String, Long> missingSince = new ConcurrentHashMap<>();
	/** When we first saw a pending member already holding the approved rank. */
	private final Map<String, Long> givenSince = new ConcurrentHashMap<>();

	private volatile String selectedKey;
	private volatile long selectedAt;
	private volatile long lastOpenRefresh;
	private volatile long lastLinksRefresh;
	private volatile String connectionStatus = "Not connected";
	/** Discord name from the last successful /me, or null if not known yet. */
	private volatile String connectedAs;
	/** True while the status line shows a temporary error that the next successful fetch should clear. */
	private volatile boolean statusIsError;

	/** One clan member as seen in the clan settings. */
	private static final class MemberState
	{
		final String name;
		final String title;
		final int rank;
		final LocalDate joined;

		MemberState(String name, String title, int rank, LocalDate joined)
		{
			this.name = name;
			this.title = title;
			this.rank = rank;
			this.joined = joined;
		}
	}

	@Provides
	Norge07Config provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(Norge07Config.class);
	}

	@Inject
	private net.runelite.client.game.SpriteManager spriteManager;

	@Override
	protected void startUp()
	{
		overlayManager.add(overlay);

		panel = new Norge07Panel(this::refreshNow, api::appLink, this::openEditor);
		// The game's own "changed name" icon from the friends list.
		spriteManager.getSpriteAsync(net.runelite.api.gameval.SpriteID.FRIENDS_CHANGED_NAME, 0,
			image -> SwingUtilities.invokeLater(() -> Norge07Panel.setPreviousNameIcon(image)));
		BufferedImage icon = ImageUtil.loadImageResource(getClass(), "panel_icon.png");
		navButton = NavigationButton.builder()
			.tooltip("07Norge Staff")
			.icon(icon)
			.priority(8)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);

		restartConnection();
		chatTask = executor.scheduleWithFixedDelay(this::flushChat, 5, 5, TimeUnit.SECONDS);
	}

	@Override
	protected void shutDown()
	{
		MemberEditDialog dialog = editDialog;
		editDialog = null;
		if (dialog != null)
		{
			SwingUtilities.invokeLater(dialog::dispose);
		}
		overlayManager.remove(overlay);
		clientToolbar.removeNavigation(navButton);
		cancelRefresh();
		if (chatTask != null)
		{
			chatTask.cancel(false);
			chatTask = null;
		}
		if (announceTask != null)
		{
			announceTask.cancel(false);
		}
		if (cleanupTask != null)
		{
			cleanupTask.cancel(false);
			cleanupTask = null;
			announceTask = null;
		}
		chatQueue.clear();
		chatPausedUntil = 0;

		pendingByKey = Collections.emptyMap();
		announcedRankUps.clear();
		restoreByKey = Collections.emptyMap();
		storedByKey = Collections.emptyMap();
		linksByKey = Collections.emptyMap();
		notesByKey = Collections.emptyMap();
		currentTitleByKey = Collections.emptyMap();
		membersInfoByKey = Collections.emptyMap();
		clanNamesByKey = Collections.emptyMap();
		lastMembers = null;
		reportsInFlight.clear();
		lastSeenLocal.clear();
		lastSeenSent.clear();
		onlineKeys = Collections.emptySet();
		reportRetryAt.clear();
		reportsFailed.clear();
		missingSince.clear();
		givenSince.clear();
		selectedKey = null;
		panel = null;
		navButton = null;
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!Norge07Config.GROUP.equals(event.getGroup()))
		{
			return;
		}
		switch (event.getKey())
		{
			case "token":
				restartConnection();
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			loadChatIcon();
			if (freshLogin)
			{
				freshLogin = false;
				// The chat (or the Chat History plugin) can keep the reminder from the last session; remove it
				// just before a new one may be shown, so an old reminder is never mistaken for a new one.
				if (cleanupTask != null)
				{
					cleanupTask.cancel(false);
				}
				cleanupTask = executor.schedule(() -> clientThread.invokeLater(this::removeOldAnnouncements),
					ANNOUNCE_DELAY_SECONDS - 1, TimeUnit.SECONDS);
				// Remind on every login while approved applications are still waiting.
				if (hasWaitingRankUps())
				{
					announcePending = true;
				}
			}
			scheduleAnnounce();
		}
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			freshLogin = true;
			removeOldAnnouncements();
		}
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			otherClan = null;
			noClanTicks = 0;
			selectedKey = null;
			lastMembers = null;
			currentTitleByKey = Collections.emptyMap();
			clanNamesByKey = Collections.emptyMap();
			updatePanel();
		}
	}

	/** Collects clan chat lines and clan broadcasts for the Discord chat log. */
	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		ChatMessageType type = event.getType();
		if (type == ChatMessageType.CONSOLE)
		{
			removeIfReplayedAnnouncement(event.getMessageNode());
			return;
		}
		if (type == ChatMessageType.WELCOME && event.getMessage().startsWith("Welcome to Old School RuneScape"))
		{
			// The Chat History plugin puts the last session's messages back while handling this message;
			// once that is done, remove an old reminder among them.
			clientThread.invokeLater(this::removeOldAnnouncements);
			return;
		}
		if (type != ChatMessageType.CLAN_CHAT && type != ChatMessageType.CLAN_MESSAGE)
		{
			return;
		}
		if (type == ChatMessageType.CLAN_CHAT)
		{
			checkLinkCode(event);
		}
		if (!api.isConfigured() || System.currentTimeMillis() < chatPausedUntil)
		{
			return;
		}
		ClanChannel channel = client.getClanChannel();
		String clanName = CLAN_NAME;
		if (channel == null || channel.getName() == null || clanName.isEmpty()
			|| !Names.key(channel.getName()).equals(Names.key(clanName)))
		{
			return;
		}
		String message = Text.removeTags(event.getMessage() == null ? "" : event.getMessage()).trim();
		if (message.isEmpty())
		{
			return;
		}
		// The game's own hint when you log in, not something anyone said.
		if (type == ChatMessageType.CLAN_MESSAGE && message.toLowerCase(Locale.ROOT).startsWith("to talk in your"))
		{
			return;
		}
		String name = type == ChatMessageType.CLAN_CHAT && event.getName() != null
			? Text.removeTags(event.getName()).replace(' ', ' ').trim()
			: null;
		if (chatQueue.size() < MAX_CHAT_QUEUE)
		{
			chatQueue.add(new ApiResponses.ChatLine(type == ChatMessageType.CLAN_CHAT ? "chat" : "broadcast",
				name, message, Instant.now().toString()));
		}
	}

	/** Sends waiting clan chat lines to the bot (every few seconds). */
	private void flushChat()
	{
		flushChatNow();
	}

	/**
	 * A member who ran /link in Discord types "!link 123456" in clan chat. The sender's
	 * name proves they own the account; the bot links them and gives them their rank role.
	 */
	private void checkLinkCode(ChatMessage event)
	{
		if (!api.isConfigured() || event.getName() == null)
		{
			return;
		}
		String message = Text.removeTags(event.getMessage() == null ? "" : event.getMessage()).trim();
		java.util.regex.Matcher m = LINK_CODE.matcher(message);
		if (!m.matches())
		{
			return;
		}
		ClanChannel channel = client.getClanChannel();
		String clanName = CLAN_NAME;
		if (channel == null || channel.getName() == null || clanName.isEmpty()
			|| !Names.key(channel.getName()).equals(Names.key(clanName)))
		{
			return;
		}
		String code = m.group(1);
		String rsn = Text.removeTags(event.getName()).replace(' ', ' ').trim();
		if (!linkCodesSent.add(code + ":" + Names.key(rsn)))
		{
			return;
		}
		String checkedBy = localPlayerName();
		executor.execute(() -> api.linkVerify(new ApiResponses.LinkVerify(code, rsn, checkedBy), result ->
		{
			if (result.status == 200)
			{
				chat(rsn + " is now linked to their Discord user.");
			}
			else if (result.status == 422)
			{
				chat(rsn + " typed a /link code that belongs to another character.");
			}
		}));
	}

	private void flushChatNow()
	{
		if (chatQueue.isEmpty() || !api.isConfigured())
		{
			return;
		}
		List<ApiResponses.ChatLine> batch = new ArrayList<>();
		ApiResponses.ChatLine line;
		while (batch.size() < MAX_CHAT_PER_REPORT && (line = chatQueue.poll()) != null)
		{
			batch.add(line);
		}
		api.chat(new ApiResponses.Chat(CLAN_NAME, localPlayerName(), batch), result ->
		{
			if (result.status == 200 && result.body != null && Boolean.FALSE.equals(result.body.getEnabled()))
			{
				// No channel chosen in Discord: stop collecting for a while.
				chatPausedUntil = System.currentTimeMillis() + CHAT_PAUSE_MS;
				chatQueue.clear();
			}
		});
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() != InterfaceID.CLANS_MEMBERS)
		{
			return;
		}
		long now = System.currentTimeMillis();
		if (now - lastOpenRefresh > OPEN_REFRESH_THROTTLE_MS)
		{
			lastOpenRefresh = now;
			refreshNow();
		}
	}

	/**
	 * Remembers which member you clicked in the member list, so a rank change
	 * that follows can be attributed to you.
	 */
	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		Widget widget = event.getWidget();
		if (widget == null || WidgetUtil.componentToInterface(widget.getId()) != InterfaceID.CLANS_MEMBERS)
		{
			return;
		}

		int component = widget.getId();
		if (component == InterfaceID.ClansMembers.NAME
			|| component == InterfaceID.ClansMembers.COLUMN1
			|| component == InterfaceID.ClansMembers.COLUMN2)
		{
			String key = memberKeyAtRow(widget.getBounds());
			if (key != null)
			{
				selectedKey = key;
				selectedAt = System.currentTimeMillis();
			}
		}
		else if (selectedKey != null && isDropdownComponent(component))
		{
			// Picking an option in the rank menu keeps the selection fresh.
			selectedAt = System.currentTimeMillis();
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		ClanSettings clan = client.getClanSettings();
		if (clan == null)
		{
			// Clan settings can be missing for a moment after login; only then is the account without a clan.
			if (client.getGameState() == GameState.LOGGED_IN && ++noClanTicks >= NO_CLAN_TICKS && otherClan == null)
			{
				setOtherClan("");
			}
			return;
		}
		noClanTicks = 0;
		if (clan.getName() != null && !Names.key(clan.getName()).equals(Names.key(CLAN_NAME)))
		{
			String name = Text.removeTags(clan.getName()).replace('\u00a0', ' ');
			if (!name.equals(otherClan))
			{
				setOtherClan(name);
			}
			return;
		}
		if (otherClan != null)
		{
			setOtherClan(null);
		}

		// The rank window names the member it is for; that is who you are changing.
		RankPopup popup = RankPopup.find(client);
		if (popup != null)
		{
			selectedKey = Names.key(popup.memberName);
			selectedAt = System.currentTimeMillis();
		}

		Map<String, MemberState> members = new HashMap<>();
		Map<String, String> titles = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		for (ClanMember member : clan.getMembers())
		{
			String key = Names.key(member.getName());
			ClanTitle title = clan.titleForRank(member.getRank());
			String titleName = title == null ? null : title.getName();
			members.put(key, new MemberState(Text.removeTags(member.getName()), titleName, member.getRank().getRank(), member.getJoinDate()));
			titles.put(key, titleName);
			names.put(key, Text.removeTags(member.getName()).replace(' ', ' '));
		}

		boolean membersChanged = !titles.equals(currentTitleByKey) || !names.equals(clanNamesByKey);
		if (membersChanged)
		{
			currentTitleByKey = Collections.unmodifiableMap(titles);
			clanNamesByKey = Collections.unmodifiableMap(names);
			updatePanel();
		}

		long now = System.currentTimeMillis();
		boolean connected = api.isConfigured();
		boolean ourClan = isConfiguredClan(clan);

		if (ourClan && (membersChanged || rosterSnapshot == null))
		{
			List<ApiResponses.RosterMember> roster = new ArrayList<>();
			for (MemberState member : members.values())
			{
				roster.add(new ApiResponses.RosterMember(member.name.replace(' ', ' '), member.title,
					member.joined == null ? null : member.joined.toString()));
			}
			rosterSnapshot = roster;
			rosterDirty = true;
		}

		if (ourClan && ++tickCount % LAST_SEEN_EVERY_TICKS == 0)
		{
			collectLastSeen(names);
		}
		String selected = selectedKey;
		boolean selectionFresh = selected != null && now - selectedAt <= SELECTION_WINDOW_MS;

		// 1. Rank changes seen as they happen (member was in the clan both before and after).
		Map<String, MemberState> previous = lastMembers;
		lastMembers = ourClan ? members : null;
		if (connected && ourClan && previous != null)
		{
			for (Map.Entry<String, MemberState> entry : members.entrySet())
			{
				MemberState before = previous.get(entry.getKey());
				MemberState after = entry.getValue();
				if (before != null && before.rank != after.rank)
				{
					boolean byMe = selectionFresh && entry.getKey().equals(selected);
					onLiveRankChange(entry.getKey(), before, after, byMe);
				}
			}
		}

		// 2. Members who rejoined and should get their saved rank back, and changes made while nobody was watching.
		updateRestores(clan, members, connected && ourClan);

		if (!connected)
		{
			return;
		}

		// 3. Approved applications.
		for (Map.Entry<String, PendingRankUp> entry : pendingByKey.entrySet())
		{
			String key = entry.getKey();
			PendingRankUp rankUp = entry.getValue();
			if (isIgnored(key))
			{
				// Leaders (Owner, Administrator, ...) keep their rank: close the application in the bot
				// so it does not come back next time.
				dismiss(rankUp, titles.get(key), now);
				continue;
			}
			if (!titles.containsKey(key))
			{
				checkNotInClan(clan, key, rankUp, now);
				continue;
			}
			missingSince.remove(key);

			if (!Names.sameRank(titles.get(key), rankUp.getTargetRank()))
			{
				givenSince.remove(key);
				continue;
			}
			// Only the person who made the change reports it, so the log in Discord shows the right name.
			if (selectionFresh && key.equals(selected))
			{
				report(rankUp, now, false);
			}
			else if (now - givenSince.computeIfAbsent(key, k -> now) >= OBSERVED_REPORT_DELAY_MS)
			{
				// Given some other way (another client, too long after clicking, or before the plugin ran):
				// close the application anyway, without claiming who gave the rank.
				report(rankUp, now, true);
			}
		}
	}

	/**
	 * A member's rank changed while we were watching. Reports it as a manual
	 * change unless it finished an application or gave back a saved rank.
	 */
	private void onLiveRankChange(String key, MemberState before, MemberState after, boolean byMe)
	{
		if (isIgnoredTitle(before.title) || isIgnoredTitle(after.title) || after.title == null)
		{
			return;
		}
		PendingRankUp application = pendingByKey.get(key);
		if (application != null && Names.sameRank(after.title, application.getTargetRank()))
		{
			// Finishes an application: reported with /completed instead.
			return;
		}
		PendingRankUp restore = restoreByKey.get(key);
		if (restore != null && Names.sameRank(after.title, restore.getTargetRank()))
		{
			if (byMe)
			{
				reportRestored(restore, after);
			}
			return;
		}
		if (restore != null && !byMe)
		{
			// A member who rejoined gets a default rank first: that is not a manual change, and must not
			// overwrite the saved rank they should get back. Only a change made by us here counts.
			return;
		}
		StoredRank stored = storedByKey.get(key);
		if (stored != null && Names.sameRank(after.title, stored.getRank()))
		{
			// Already what the bot has saved.
			return;
		}
		reportRankChanged(key, after.name, before.title, after.title, byMe, "live");
	}

	/**
	 * Compares saved ranks with the clan. A member who joined (again) on or
	 * after the date their rank was saved, and now has a lower rank, should get
	 * it back. Any other difference means the rank was changed by hand while no
	 * one with the plugin was online, so the saved rank is updated.
	 */
	private void updateRestores(ClanSettings clan, Map<String, MemberState> members, boolean mayReport)
	{
		Map<String, StoredRank> stored = storedByKey;
		Map<String, PendingRankUp> restores = new LinkedHashMap<>();
		Map<String, Integer> rankValues = null;

		for (Map.Entry<String, StoredRank> entry : stored.entrySet())
		{
			String key = entry.getKey();
			StoredRank saved = entry.getValue();
			MemberState member = members.get(key);
			if (member == null || member.title == null || saved.getRank() == null)
			{
				continue;
			}
			if (Names.sameRank(member.title, saved.getRank())
				|| isIgnoredTitle(member.title) || isIgnoredTitle(saved.getRank())
				|| pendingByKey.containsKey(key))
			{
				continue;
			}
			if (rankValues == null)
			{
				rankValues = rankValues(clan);
			}
			Integer savedValue = rankValues.get(rankKey(saved.getRank()));
			if (savedValue == null)
			{
				// The saved rank does not exist in the clan (renamed?): leave it alone.
				continue;
			}

			LocalDate savedOn = parseDate(saved.getUpdatedAt());
			// The join date is a game date (day only, not UTC), so allow one day of difference.
			boolean joinedSince = member.joined == null || savedOn == null || !member.joined.isBefore(savedOn.minusDays(1));
			if (member.rank < savedValue && joinedSince)
			{
				restores.put(key, restoreItem(saved, member));
			}
			else if (mayReport)
			{
				reportRankChanged(key, member.name, saved.getRank(), member.title, false, "later");
			}
		}

		boolean changed = !restores.keySet().equals(restoreByKey.keySet());
		restoreByKey = Collections.unmodifiableMap(restores);
		if (changed)
		{
			updatePanel();
		}
	}

	private static PendingRankUp restoreItem(StoredRank saved, MemberState member)
	{
		PendingRankUp item = new PendingRankUp();
		item.setApplicationId(null);
		item.setRsn(member.name);
		item.setTargetRank(saved.getRank());
		item.setDiscordId(saved.getDiscordId());
		item.setDiscordName(saved.getDiscordName());
		item.setApprovedBy(saved.getUpdatedBy());
		item.setApprovedAt(saved.getUpdatedAt());
		item.setRestore(true);
		return item;
	}

	/** Rank title (lower case) → rank number, for comparing which rank is higher. */
	private static Map<String, Integer> rankValues(ClanSettings clan)
	{
		Map<String, Integer> values = new HashMap<>();
		for (int rank = -1; rank <= 127; rank++)
		{
			ClanTitle title = clan.titleForRank(new ClanRank(rank));
			if (title != null && title.getName() != null)
			{
				values.putIfAbsent(rankKey(title.getName()), rank);
			}
		}
		return values;
	}

	private static String rankKey(String title)
	{
		return Names.stripTags(title).trim().toLowerCase(Locale.ROOT);
	}

	private static LocalDate parseDate(String iso)
	{
		if (iso == null)
		{
			return null;
		}
		try
		{
			return Instant.parse(iso).atZone(ZoneOffset.UTC).toLocalDate();
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
	}

	/** True while the logged-in account is not in 07Norge: the plugin shows and sends nothing for it. */
	boolean isNotInClan()
	{
		return otherClan != null;
	}

	private void setOtherClan(String name)
	{
		otherClan = name;
		if (name != null)
		{
			// Nothing from another clan is kept or shown.
			selectedKey = null;
			lastMembers = null;
			currentTitleByKey = Collections.emptyMap();
			clanNamesByKey = Collections.emptyMap();
		}
		updatePanel();
	}

	private boolean isConfiguredClan(ClanSettings clan)
	{
		String clanName = CLAN_NAME;
		return !clanName.isEmpty() && clan.getName() != null && !clan.getMembers().isEmpty()
			&& Names.key(clan.getName()).equals(Names.key(clanName));
	}

	/**
	 * Notes who is online now (in the clan chat) and, when the member list shows
	 * the Last seen column, every date in it.
	 */
	private void collectLastSeen(Map<String, String> clanNames)
	{
		boolean changed = false;
		String today = LocalDate.now(ZoneOffset.UTC).toString();

		Set<String> online = new HashSet<>();
		ClanChannel channel = client.getClanChannel();
		if (channel != null)
		{
			for (ClanChannelMember member : channel.getMembers())
			{
				String key = Names.key(member.getName());
				String name = clanNames.get(key);
				if (name != null)
				{
					online.add(key);
					changed |= noteSeen(key, name, today);
				}
			}
		}
		if (!online.equals(onlineKeys))
		{
			onlineKeys = Collections.unmodifiableSet(online);
			changed = true;
		}

		for (Map.Entry<String, LocalDate> entry : MemberListOverlay.readLastSeenColumn(client).entrySet())
		{
			changed |= noteSeen(Names.key(entry.getKey()), entry.getKey(), entry.getValue().toString());
		}

		if (changed)
		{
			updatePanel();
		}
	}

	private boolean noteSeen(String key, String name, String date)
	{
		String[] old = lastSeenLocal.get(key);
		if (old != null && date.compareTo(old[1]) <= 0)
		{
			return false;
		}
		lastSeenLocal.put(key, new String[]{name, date});
		return true;
	}

	/** Newest last seen date the plugin knows for the member (from this client or the bot), YYYY-MM-DD, or null. */
	String knownLastSeen(String rsn)
	{
		String key = Names.key(rsn);
		MemberInfo info = membersInfoByKey.get(key);
		String best = info == null ? null : info.getLastSeen();
		String[] local = lastSeenLocal.get(key);
		if (local != null && (best == null || local[1].compareTo(best) > 0))
		{
			best = local[1];
		}
		return best;
	}

	/** Newest known last seen date per member (from this client and from the bot), YYYY-MM-DD. */
	private Map<String, String> mergedLastSeen()
	{
		Map<String, String> out = new HashMap<>();
		for (Map.Entry<String, MemberInfo> entry : membersInfoByKey.entrySet())
		{
			if (entry.getValue().getLastSeen() != null)
			{
				out.put(entry.getKey(), entry.getValue().getLastSeen());
			}
		}
		for (Map.Entry<String, String[]> entry : lastSeenLocal.entrySet())
		{
			out.merge(entry.getKey(), entry.getValue()[1], (a, b) -> a.compareTo(b) >= 0 ? a : b);
		}
		return out;
	}

	/** Sends last seen dates the bot does not have yet. */
	private void sendLastSeen()
	{
		List<ApiResponses.LastSeenEntry> entries = new ArrayList<>();
		Map<String, String> batch = new HashMap<>();
		for (Map.Entry<String, String[]> entry : lastSeenLocal.entrySet())
		{
			String key = entry.getKey();
			String date = entry.getValue()[1];
			MemberInfo info = membersInfoByKey.get(key);
			String known = lastSeenSent.get(key);
			if (info != null && info.getLastSeen() != null && (known == null || info.getLastSeen().compareTo(known) > 0))
			{
				known = info.getLastSeen();
			}
			if (known != null && date.compareTo(known) <= 0)
			{
				continue;
			}
			entries.add(new ApiResponses.LastSeenEntry(entry.getValue()[0], date));
			batch.put(key, date);
			if (entries.size() >= MAX_LAST_SEEN_PER_REPORT)
			{
				break;
			}
		}
		if (entries.isEmpty())
		{
			return;
		}
		api.lastSeen(new ApiResponses.LastSeen(entries), result ->
		{
			if (result.status == 200)
			{
				lastSeenSent.putAll(batch);
			}
		});
	}

	private void dismiss(PendingRankUp rankUp, String currentRank, long now)
	{
		String id = DISMISS_PREFIX + rankUp.getApplicationId();
		if (!startReport(id, now))
		{
			return;
		}
		ApiResponses.Dismiss body = new ApiResponses.Dismiss(rankUp.getApplicationId(), rankUp.getRsn(), currentRank, localPlayerName());
		api.dismiss(body, result ->
		{
			reportsInFlight.remove(id);
			if (result.status == 200 || result.status == 409)
			{
				removePending(rankUp);
			}
			else
			{
				handleFailure(id, result, null);
			}
		});
	}

	/** Sends the clan list seen in game, when it has changed (at most every couple of minutes). */
	private void sendRoster()
	{
		List<ApiResponses.RosterMember> roster = rosterSnapshot;
		long now = System.currentTimeMillis();
		if (!rosterDirty || roster == null || roster.isEmpty() || now - lastRosterSent < ROSTER_SEND_INTERVAL_MS)
		{
			return;
		}
		lastRosterSent = now;
		rosterDirty = false;
		api.sendRoster(new ApiResponses.RosterUpload(CLAN_NAME, localPlayerName(), roster), result ->
		{
			if (result.status != 200)
			{
				rosterDirty = true;
			}
		});
	}

	/**
	 * Tells the bot that an approved applicant is not a member of the clan, so
	 * it can reject the application and ask them to join first. Only done when
	 * you are logged in to the configured clan, the member list is loaded, and
	 * the grace period has passed.
	 */
	private void checkNotInClan(ClanSettings clan, String key, PendingRankUp rankUp, long now)
	{
		if (!isConfiguredClan(clan))
		{
			return;
		}

		long since = missingSince.computeIfAbsent(key, k -> now);
		long waitingSince = since;
		if (rankUp.getApprovedAt() != null)
		{
			try
			{
				waitingSince = Math.min(since, Instant.parse(rankUp.getApprovedAt()).toEpochMilli());
			}
			catch (DateTimeParseException ignored)
			{
				// Fall back to when this client first saw the member missing.
			}
		}
		// Both the application and our own observation must be old enough.
		if (now - waitingSince < NOT_IN_CLAN_GRACE_MS || now - since < 30_000)
		{
			return;
		}

		String id = NOT_IN_CLAN_PREFIX + rankUp.getApplicationId();
		if (!startReport(id, now))
		{
			return;
		}

		ApiResponses.NotInClan body = new ApiResponses.NotInClan(
			rankUp.getApplicationId(),
			rankUp.getRsn(),
			clan.getName(),
			localPlayerName(),
			nowIso());

		api.notInClan(body, result ->
		{
			reportsInFlight.remove(id);
			if (result.status == 200 || result.status == 409)
			{
				removePending(rankUp);
				missingSince.remove(key);
				chat(rankUp.getRsn() + " is not in the clan. The application was rejected in Discord and they were asked to join first.");
			}
			else
			{
				handleFailure(id, result, "Could not report that " + rankUp.getRsn() + " is not in the clan");
			}
		});
	}

	private void reportRankChanged(String key, String rsn, String oldRank, String newRank, boolean byMe, String detected)
	{
		String id = RANK_CHANGED_PREFIX + key + ":" + rankKey(newRank);
		if (!startReport(id, System.currentTimeMillis()))
		{
			return;
		}
		String me = localPlayerName();
		ApiResponses.RankChanged body = new ApiResponses.RankChanged(
			rsn, oldRank, newRank, byMe ? me : null, me, detected, nowIso());

		api.rankChanged(body, result ->
		{
			reportsInFlight.remove(id);
			if (result.status == 200)
			{
				saveLocally(key, rsn, newRank, "manual");
			}
			else
			{
				handleFailure(id, result, null);
			}
		});
	}

	private void reportRestored(PendingRankUp restore, MemberState member)
	{
		String key = Names.key(member.name);
		String id = RESTORED_PREFIX + key + ":" + rankKey(restore.getTargetRank());
		if (!startReport(id, System.currentTimeMillis()))
		{
			return;
		}
		ApiResponses.Restored body = new ApiResponses.Restored(member.name, restore.getTargetRank(), localPlayerName(), nowIso());
		api.restored(body, result ->
		{
			reportsInFlight.remove(id);
			if (result.status == 200)
			{
				chat(member.name + " got " + restore.getTargetRank() + " back. Logged in Discord.");
			}
			else
			{
				handleFailure(id, result, null);
			}
		});
	}

	// ---------------------------------------------------------------------
	// State used by the overlay and panel

	/** The application or saved rank this member should get, or null. */
	PendingRankUp pendingFor(String rsn)
	{
		String key = Names.key(rsn);
		if (isIgnored(key))
		{
			return null;
		}
		PendingRankUp application = pendingByKey.get(key);
		return application != null ? application : restoreByKey.get(key);
	}

	/**
	 * True when the member's current rank is one of the configured ignored
	 * ranks (for example Owner or Administrator). Their applications are hidden
	 * and never reported.
	 */
	private boolean isIgnored(String key)
	{
		return isIgnoredTitle(currentTitleByKey.get(key));
	}

	/** True when the member has one of the ignored ranks (Owner, Administrator, ...). */
	boolean hasIgnoredRank(String rsn)
	{
		return isIgnored(Names.key(rsn));
	}

	/** Earlier names of the member (newest first), or an empty list. */
	List<String> previousNames(String rsn)
	{
		MemberInfo info = membersInfoByKey.get(Names.key(rsn));
		return info == null || info.getPreviousNames() == null ? Collections.emptyList() : info.getPreviousNames();
	}

	/** Members are only checked, and data only sent, while logged in to this clan. */
	static final String CLAN_NAME = "07Norge";

	/** How often approved rank-ups and member data are fetched from the bot. */
	private static final int REFRESH_SECONDS = 60;

	/** Staff ranks: members with these are removed from the lists and never highlighted. */
	private static final String[] IGNORED_RANKS = {"Owner", "Deputy Owner", "General", "Colonel", "Administrator"};

	private boolean isIgnoredTitle(String title)
	{
		if (title == null)
		{
			return false;
		}
		for (String rank : IGNORED_RANKS)
		{
			if (Names.sameRank(rank, title))
			{
				return true;
			}
		}
		return false;
	}

	DiscordLink linkFor(String rsn)
	{
		return linksByKey.get(Names.key(rsn));
	}

	/** Staff notes about this member, or null. */
	MemberNotes notesFor(String rsn)
	{
		MemberNotes notes = notesByKey.get(Names.key(rsn));
		return notes == null || notes.getNotes() == null || notes.getNotes().isEmpty() ? null : notes;
	}

	/** The member's current rank title in game, or null if unknown. */
	String currentTitle(String rsn)
	{
		return currentTitleByKey.get(Names.key(rsn));
	}

	/**
	 * True when the member is still waiting for the approved (or saved) rank in
	 * game. Members not found in the clan settings yet are treated as waiting.
	 */
	boolean needsRankChange(String rsn)
	{
		PendingRankUp rankUp = pendingFor(rsn);
		if (rankUp == null)
		{
			return false;
		}
		return !Names.sameRank(currentTitleByKey.get(Names.key(rsn)), rankUp.getTargetRank());
	}

	static boolean isDropdownComponent(int component)
	{
		return component == InterfaceID.ClansMembers.DROPDOWN_CONTAINER
			|| component == InterfaceID.ClansMembers.DROPDOWN_BOX
			|| component == InterfaceID.ClansMembers.OPTIONS1
			|| component == InterfaceID.ClansMembers.OPTIONS2;
	}

	/**
	 * Finds the member name shown on the same row as {@code bounds} in the
	 * name column of the member list.
	 */
	String memberKeyAtRow(Rectangle bounds)
	{
		Widget nameRow = MemberListOverlay.nameWidgetAtY(client, bounds == null ? -1 : (int) bounds.getCenterY());
		if (nameRow == null)
		{
			return null;
		}
		String name = Text.removeTags(nameRow.getText()).trim();
		return name.isEmpty() ? null : Names.key(name);
	}

	// ---------------------------------------------------------------------
	// Networking

	private void restartConnection()
	{
		cancelRefresh();
		pendingByKey = Collections.emptyMap();
		announcedRankUps.clear();
		restoreByKey = Collections.emptyMap();
		storedByKey = Collections.emptyMap();
		linksByKey = Collections.emptyMap();
		notesByKey = Collections.emptyMap();
		membersInfoByKey = Collections.emptyMap();
		lastLinksRefresh = 0;
		connectedAs = null;
		pendingVersion = null;

		if (config.token().trim().isEmpty())
		{
			setStatus("Paste your token from /plugin-token hent in the plugin settings.");
			return;
		}
		if (!api.isConfigured())
		{
			setStatus("The API URL is not valid.");
			return;
		}

		setStatus("Connecting…");
		api.me(result ->
		{
			if (result.ok())
			{
				connectedAs = result.body.getDiscordName();
				setStatus("Connected as " + connectedAs);
				applyPermissions(result.body.getPermissions());
			}
			else
			{
				setErrorStatus(describeError(result));
			}
		});

		refreshTask = executor.scheduleWithFixedDelay(this::safeRefresh, 0, REFRESH_SECONDS, TimeUnit.SECONDS);
		startLive();
	}

	private void startLive()
	{
		pollLive(++liveGeneration);
	}

	/** Keeps one /pending/wait call open; each answer is applied and the next call started. */
	private void pollLive(int generation)
	{
		if (generation != liveGeneration || !api.isConfigured())
		{
			return;
		}
		liveCall = api.pendingWait(pendingVersion, result ->
		{
			if (generation != liveGeneration)
			{
				return;
			}
			if (result.ok() && result.body.getVersion() != null)
			{
				if (!Boolean.FALSE.equals(result.body.getChanged()))
				{
					applyPending(result);
				}
				pollLive(generation);
			}
			else if (result.status == 404 || result.status == 405 || result.ok() || result.status == 401)
			{
				// An older bot without live updates, or a bad token: the regular refresh still runs and shows the status.
				log.debug("Live updates not available ({})", result.status);
			}
			else
			{
				liveRetryTask = executor.schedule(() -> pollLive(generation), LIVE_RETRY_MS, TimeUnit.MILLISECONDS);
			}
		});
	}

	private void stopLive()
	{
		liveGeneration++;
		okhttp3.Call call = liveCall;
		liveCall = null;
		if (call != null)
		{
			call.cancel();
		}
		ScheduledFuture<?> retry = liveRetryTask;
		liveRetryTask = null;
		if (retry != null)
		{
			retry.cancel(false);
		}
	}

	private void cancelRefresh()
	{
		stopLive();
		if (refreshTask != null)
		{
			refreshTask.cancel(false);
			refreshTask = null;
		}
	}

	/** Opens (or reopens) the window for editing a member's Discord link, 07Modge link and notes. Runs on the EDT. */
	private void openEditor(String rsn, MemberInfo info)
	{
		if (editDialog != null)
		{
			editDialog.dispose();
		}
		MemberInfo current = info;
		if (current == null)
		{
			current = new MemberInfo();
			current.setRsn(rsn);
		}
		editDialog = new MemberEditDialog(SwingUtilities.getWindowAncestor(panel), rsn, current, api, this::refreshNow);
		editDialog.setVisible(true);
	}

	private void refreshNow()
	{
		if (api.isConfigured())
		{
			executor.execute(this::safeRefresh);
		}
	}

	/**
	 * Runs {@link #refresh()} and never lets an exception escape: an uncaught
	 * exception would stop {@code scheduleWithFixedDelay} for good.
	 */
	private void safeRefresh()
	{
		try
		{
			refresh();
		}
		catch (Exception e)
		{
			log.warn("Refresh from the clan bot failed", e);
		}
	}

	/** Applies the approved rank-ups from /pending or /pending/wait. */
	private synchronized void applyPending(RankApiClient.Result<ApiResponses.Pending> result)
	{
		if (!result.ok())
		{
			setErrorStatus(describeError(result));
			return;
		}
		markConnected();
		if (result.body.getVersion() != null)
		{
			pendingVersion = result.body.getVersion();
		}
		List<PendingRankUp> list = result.body.getPending();
		Map<String, PendingRankUp> map = new LinkedHashMap<>();
		Set<String> ids = new HashSet<>();
		if (list != null)
		{
			for (PendingRankUp rankUp : list)
			{
				if (rankUp.getRsn() == null || rankUp.getTargetRank() == null || rankUp.getApplicationId() == null)
				{
					continue;
				}
				map.put(Names.key(rankUp.getRsn()), rankUp);
				ids.add(rankUp.getApplicationId());
			}
		}
		pendingByKey = Collections.unmodifiableMap(map);
		announceRankUps(map.values());
		// Forget failed application reports for applications that are gone; rank reports are kept for the session.
		reportsFailed.removeIf(id -> isApplicationReport(id) && !ids.contains(applicationIdOf(id)));
		reportRetryAt.keySet().removeIf(id -> isApplicationReport(id) && !ids.contains(applicationIdOf(id)));
		missingSince.keySet().retainAll(map.keySet());
		givenSince.keySet().retainAll(map.keySet());
		updatePanel();
	}

	private void refresh()
	{
		if (!api.isConfigured())
		{
			return;
		}

		sendLastSeen();
		sendRoster();

		if (clanNamesByKey.isEmpty() || savedRoster == null)
		{
			api.roster(result ->
			{
				if (result.ok())
				{
					savedRoster = result.body;
					updatePanel();
				}
			});
		}

		api.pending(this::applyPending);

		api.ranks(result ->
		{
			if (result.ok())
			{
				Map<String, StoredRank> map = new HashMap<>();
				if (result.body.getRanks() != null)
				{
					for (StoredRank saved : result.body.getRanks())
					{
						if (saved.getRsn() != null && saved.getRank() != null)
						{
							map.put(Names.key(saved.getRsn()), saved);
						}
					}
				}
				storedByKey = Collections.unmodifiableMap(map);
			}
			else if (result.status == 404 || result.status == 405)
			{
				// The bot does not have saved ranks yet.
				storedByKey = Collections.emptyMap();
			}
		});

		api.notes(result ->
		{
			if (!result.ok())
			{
				return;
			}
			Map<String, MemberNotes> map = new HashMap<>();
			if (result.body.getNotes() != null)
			{
				for (MemberNotes notes : result.body.getNotes())
				{
					if (notes.getRsn() != null)
					{
						map.put(Names.key(notes.getRsn()), notes);
					}
				}
			}
			notesByKey = Collections.unmodifiableMap(map);
		});

		api.members(result ->
		{
			if (!result.ok())
			{
				return;
			}
			Map<String, MemberInfo> map = new HashMap<>();
			if (result.body.getMembers() != null)
			{
				for (MemberInfo info : result.body.getMembers())
				{
					if (info.getRsn() != null)
					{
						map.put(Names.key(info.getRsn()), info);
					}
				}
			}
			membersInfoByKey = Collections.unmodifiableMap(map);
			updatePanel();
		});

		long now = System.currentTimeMillis();
		if (now - lastLinksRefresh > LINKS_REFRESH_MS)
		{
			lastLinksRefresh = now;
			api.links(result ->
			{
				if (!result.ok())
				{
					lastLinksRefresh = 0;
					return;
				}
				Map<String, DiscordLink> map = new HashMap<>();
				if (result.body.getLinks() != null)
				{
					for (DiscordLink link : result.body.getLinks())
					{
						if (link.getRsn() != null)
						{
							map.put(Names.key(link.getRsn()), link);
						}
					}
				}
				linksByKey = Collections.unmodifiableMap(map);
			});
		}
	}

	private static boolean isApplicationReport(String id)
	{
		return !id.startsWith(RANK_CHANGED_PREFIX) && !id.startsWith(RESTORED_PREFIX);
	}

	private static String applicationIdOf(String id)
	{
		if (id.startsWith(NOT_IN_CLAN_PREFIX))
		{
			return id.substring(NOT_IN_CLAN_PREFIX.length());
		}
		return id.startsWith(DISMISS_PREFIX) ? id.substring(DISMISS_PREFIX.length()) : id;
	}

	private void report(PendingRankUp rankUp, long now, boolean observedOnly)
	{
		String id = rankUp.getApplicationId();
		if (!startReport(id, now))
		{
			return;
		}

		ApiResponses.Completed body = new ApiResponses.Completed(
			id,
			rankUp.getRsn(),
			rankUp.getTargetRank(),
			observedOnly ? null : localPlayerName(),
			nowIso());
		if (observedOnly)
		{
			body.setObservedOnly(true);
		}

		api.completed(body, result ->
		{
			reportsInFlight.remove(id);
			if (result.status == 200 || result.status == 409)
			{
				givenSince.remove(Names.key(rankUp.getRsn()));
				removePending(rankUp);
				saveLocally(Names.key(rankUp.getRsn()), rankUp.getRsn(), rankUp.getTargetRank(), "rankup");
				chat(rankUp.getRsn() + " is now " + rankUp.getTargetRank() + ". The application is closed in Discord.");
			}
			else
			{
				handleFailure(id, result, "Could not report the rank-up for " + rankUp.getRsn());
				if (result.status >= 400 && result.status < 500 && result.status != 401)
				{
					refreshNow();
				}
			}
		});
	}

	/** Marks a report as started. False if it is already running, failed, or waiting to be retried. */
	private boolean startReport(String id, long now)
	{
		return !reportsFailed.contains(id) && reportRetryAt.getOrDefault(id, 0L) <= now && reportsInFlight.add(id);
	}

	/**
	 * Network and server errors are retried after a while; other errors are
	 * not. {@code chatPrefix} (if set) is shown in chat when the bot explains
	 * the error.
	 */
	private void handleFailure(String id, RankApiClient.Result<?> result, String chatPrefix)
	{
		if (result.status == 0 || result.status >= 500)
		{
			reportRetryAt.put(id, System.currentTimeMillis() + REPORT_RETRY_MS);
			return;
		}
		reportsFailed.add(id);
		if (result.status == 401)
		{
			setErrorStatus(describeError(result));
		}
		else if (chatPrefix != null && result.errorCode != null)
		{
			chat(chatPrefix + ": " + (result.message != null ? result.message : result.errorCode));
		}
	}

	/** Updates our copy of the saved ranks until the next refresh from the bot. */
	private void saveLocally(String key, String rsn, String rank, String source)
	{
		StoredRank saved = new StoredRank();
		saved.setRsn(rsn);
		saved.setRank(rank);
		saved.setSource(source);
		saved.setUpdatedAt(nowIso());
		StoredRank old = storedByKey.get(key);
		if (old != null)
		{
			saved.setDiscordId(old.getDiscordId());
			saved.setDiscordName(old.getDiscordName());
		}
		Map<String, StoredRank> copy = new HashMap<>(storedByKey);
		copy.put(key, saved);
		storedByKey = Collections.unmodifiableMap(copy);
	}

	private void removePending(PendingRankUp rankUp)
	{
		Map<String, PendingRankUp> copy = new LinkedHashMap<>(pendingByKey);
		copy.remove(Names.key(rankUp.getRsn()));
		pendingByKey = Collections.unmodifiableMap(copy);
		updatePanel();
	}

	private String localPlayerName()
	{
		Player local = client.getLocalPlayer();
		return local == null || local.getName() == null ? null : Text.removeTags(local.getName());
	}

	private static String nowIso()
	{
		return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
	}

	private static String describeError(RankApiClient.Result<?> result)
	{
		if (result.status == 401)
		{
			return "Token rejected. Get a new one with /plugin-token hent.";
		}
		if (result.status == 0)
		{
			return "Could not reach the bot. Check the API URL and your connection.";
		}
		if (result.status == 502 || result.status == 503 || result.status == 504)
		{
			return "The bot is restarting or busy (" + result.status + "). Trying again automatically…";
		}
		if (result.status == 429)
		{
			return "Too many requests to the bot. Trying again automatically…";
		}
		return "The bot answered with error " + result.status + (result.message != null ? ": " + result.message : "");
	}

	// ---------------------------------------------------------------------
	// UI helpers

	private void setStatus(String status)
	{
		statusIsError = false;
		connectionStatus = status;
		updatePanel();
	}

	private void setErrorStatus(String status)
	{
		statusIsError = true;
		connectionStatus = status;
		updatePanel();
	}

	/** Called after a successful fetch: clears an old error from the status line. */
	private void markConnected()
	{
		if (!statusIsError && connectedAs != null)
		{
			return;
		}
		if (connectedAs != null)
		{
			setStatus("Connected as " + connectedAs);
			return;
		}
		api.me(result ->
		{
			if (result.ok())
			{
				connectedAs = result.body.getDiscordName();
				setStatus("Connected as " + connectedAs);
				applyPermissions(result.body.getPermissions());
			}
		});
	}

	/** Shows the Edit button only to staff who may edit members (the bot checks too). */
	private void applyPermissions(List<String> permissions)
	{
		boolean canEdit = permissions == null || permissions.contains("members.edit");
		SwingUtilities.invokeLater(() ->
		{
			Norge07Panel p = panel;
			if (p != null)
			{
				p.setCanEdit(canEdit);
			}
		});
	}

	private void updatePanel()
	{
		Norge07Panel p = panel;
		if (p == null)
		{
			return;
		}
		String status = connectionStatus;
		Map<String, PendingRankUp> items = new LinkedHashMap<>();
		for (Map.Entry<String, PendingRankUp> entry : pendingByKey.entrySet())
		{
			if (!isIgnored(entry.getKey()))
			{
				items.put(entry.getKey(), entry.getValue());
			}
		}
		for (Map.Entry<String, PendingRankUp> entry : restoreByKey.entrySet())
		{
			if (!isIgnored(entry.getKey()))
			{
				items.putIfAbsent(entry.getKey(), entry.getValue());
			}
		}
		Map<String, String> titles = currentTitleByKey;
		Map<String, String> clanNames = clanNamesByKey;
		Map<String, String> memberTitles = titles;
		ApiResponses.Roster roster = savedRoster;
		if (clanNames.isEmpty() && roster != null && roster.getMembers() != null && !roster.getMembers().isEmpty())
		{
			// Logged out: show the last clan list any staff member saw.
			Map<String, String> names = new HashMap<>();
			Map<String, String> rosterTitles = new HashMap<>();
			for (ApiResponses.RosterMember member : roster.getMembers())
			{
				String key = Names.key(member.getRsn());
				names.put(key, member.getRsn());
				rosterTitles.put(key, member.getRank());
			}
			clanNames = names;
			memberTitles = rosterTitles;
		}
		Map<String, MemberInfo> infos = membersInfoByKey;
		Map<String, String> lastSeen = mergedLastSeen();
		Set<String> online = onlineKeys;
		int inactiveDays = config.inactiveDays();
		Map<String, String> finalClanNames = clanNames;
		Map<String, String> finalMemberTitles = memberTitles;
		Set<String> ignoredKeys = new HashSet<>();
		for (Map.Entry<String, String> entry : finalMemberTitles.entrySet())
		{
			if (isIgnoredTitle(entry.getValue()))
			{
				ignoredKeys.add(entry.getKey());
			}
		}
		boolean connected = api.isConfigured();
		String notInClan = otherClan;
		SwingUtilities.invokeLater(() ->
		{
			p.setNotInClan(notInClan);
			p.update(status, items, titles);
			// Nothing about members is shown until the plugin is connected to the clan bot.
			p.setConnected(connected);
			if (connected)
			{
				p.updateMembers(finalClanNames, finalMemberTitles, infos, lastSeen, online, inactiveDays, ignoredKeys);
			}
		});
	}

	/**
	 * Tells the staff member in the chat box that approved applications wait to be given in game:
	 * once after connecting if any wait, then once each time new ones are approved.
	 */
	private void announceRankUps(Collection<PendingRankUp> pending)
	{
		boolean anyNew = false;
		for (PendingRankUp rankUp : pending)
		{
			if (rankUp.isRestore() || isIgnored(Names.key(rankUp.getRsn())))
			{
				continue;
			}
			if (announcedRankUps.add(rankUp.getApplicationId()))
			{
				anyNew = true;
			}
		}
		if (anyNew && config.announceRankUps())
		{
			announcePending = true;
			scheduleAnnounce();
		}
	}

	/**
	 * Like {@link #hasWaitingRankUps()}, but once the clan list is loaded, members who already have the
	 * approved rank in game do not count (another staff member gave it, and the bot has not heard yet).
	 */
	private boolean hasRankUpsToGive()
	{
		Map<String, String> titles = currentTitleByKey;
		if (titles.isEmpty())
		{
			return hasWaitingRankUps();
		}
		for (PendingRankUp rankUp : pendingByKey.values())
		{
			String key = Names.key(rankUp.getRsn());
			if (rankUp.isRestore() || isIgnored(key))
			{
				continue;
			}
			String title = titles.get(key);
			if (title == null || !Names.sameRank(title, rankUp.getTargetRank()))
			{
				return true;
			}
		}
		return false;
	}

	/** True when at least one approved application waits to be given in game (leaders not counted). */
	private boolean hasWaitingRankUps()
	{
		for (PendingRankUp rankUp : pendingByKey.values())
		{
			if (!rankUp.isRestore() && !isIgnored(Names.key(rankUp.getRsn())))
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * Shows the waiting message ANNOUNCE_DELAY_SECONDS after the player is in game, so it is not lost
	 * among the messages shown when logging in. Before login it waits; the login starts the countdown.
	 */
	private void scheduleAnnounce()
	{
		if (!announcePending || client.getGameState() != GameState.LOGGED_IN || otherClan != null
			|| (announceTask != null && !announceTask.isDone()))
		{
			return;
		}
		announceTask = executor.schedule(() -> clientThread.invokeLater(() ->
		{
			if (!announcePending || client.getGameState() != GameState.LOGGED_IN || otherClan != null)
			{
				return;
			}
			announcePending = false;
			if (config.announceRankUps() && hasRankUpsToGive())
			{
				announceShownAt = System.currentTimeMillis();
				chat(config.announceColor(), ANNOUNCE_TEXT);
			}
		}), ANNOUNCE_DELAY_SECONDS, TimeUnit.SECONDS);
	}

	private static boolean isAnnouncement(MessageNode node)
	{
		if (node == null)
		{
			return false;
		}
		return isAnnouncementText(node.getRuneLiteFormatMessage()) || isAnnouncementText(node.getValue());
	}

	private static boolean isAnnouncementText(String text)
	{
		return text != null && text.contains("[07Norge]") && text.contains(ANNOUNCE_TEXT);
	}

	/**
	 * The Chat History plugin puts messages from the last session back in the chat after login. A reminder
	 * that was not just shown by us is such an old copy: remove it, so it is not taken for a new one.
	 */
	private void removeIfReplayedAnnouncement(MessageNode node)
	{
		if (!isAnnouncement(node) || System.currentTimeMillis() - announceShownAt < 5_000)
		{
			return;
		}
		clientThread.invokeLater(() ->
		{
			ChatLineBuffer buffer = client.getChatLineMap().get(ChatMessageType.CONSOLE.getType());
			if (buffer != null)
			{
				buffer.removeMessageNode(node);
				client.refreshChat();
			}
		});
	}

	/** Removes earlier "new rank ups waiting" reminders from the chat. Runs on the client thread. */
	private void removeOldAnnouncements()
	{
		ChatLineBuffer buffer = client.getChatLineMap().get(ChatMessageType.CONSOLE.getType());
		if (buffer == null)
		{
			return;
		}
		boolean removed = false;
		for (MessageNode node : buffer.getLines().clone())
		{
			if (node == null)
			{
				continue;
			}
			if (isAnnouncement(node))
			{
				buffer.removeMessageNode(node);
				removed = true;
			}
		}
		if (removed)
		{
			client.refreshChat();
		}
	}

	private void chat(Color color, String message)
	{
		clientThread.invokeLater(() ->
		{
			loadChatIcon();
			String text = ColorUtil.wrapWithColorTag("[07Norge] " + Text.escapeJagex(message), color)
				+ (chatIconIndex >= 0 ? " <img=" + chatIconIndex + ">" : "");
			chatMessageManager.queue(QueuedMessage.builder()
				.type(ChatMessageType.CONSOLE)
				.runeLiteFormattedMessage(text)
				.build());
		});
	}

	/**
	 * The Norwegian flag at 16 x 12 pixels: red with a white Nordic cross and a blue cross inside it.
	 * Columns 4 | 1 | 2 | 1 | 8 and rows 4 | 1 | 2 | 1 | 4, close to the real 6:1:2:1:12 proportions.
	 */
	private static BufferedImage norwegianFlag()
	{
		final int red = 0xFFBA0C2F;
		final int white = 0xFFFFFFFF;
		final int blue = 0xFF00205B;
		BufferedImage flag = new BufferedImage(16, 12, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 16; x++)
		{
			for (int y = 0; y < 12; y++)
			{
				boolean blueCross = (x == 5 || x == 6) || (y == 5 || y == 6);
				boolean whiteCross = (x >= 4 && x <= 7) || (y >= 4 && y <= 7);
				flag.setRGB(x, y, blueCross ? blue : whiteCross ? white : red);
			}
		}
		return flag;
	}

	/** Adds a small Norwegian flag to the chat icons once, so messages can show it with an img tag. */
	private void loadChatIcon()
	{
		if (chatIconIndex >= 0)
		{
			return;
		}
		IndexedSprite[] modIcons = client.getModIcons();
		if (modIcons == null)
		{
			return;
		}
		BufferedImage image = norwegianFlag();
		IndexedSprite[] icons = Arrays.copyOf(modIcons, modIcons.length + 1);
		icons[modIcons.length] = ImageUtil.getImageIndexedSprite(image, client);
		client.setModIcons(icons);
		chatIconIndex = modIcons.length;
	}

	private void chat(String message)
	{
		String formatted = new ChatMessageBuilder()
			.append("[07Norge] ")
			.append(message)
			.build();
		clientThread.invokeLater(() -> chatMessageManager.queue(QueuedMessage.builder()
			.type(ChatMessageType.CONSOLE)
			.runeLiteFormattedMessage(formatted)
			.build()));
	}
}
