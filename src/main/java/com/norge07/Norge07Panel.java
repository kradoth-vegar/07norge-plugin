package com.norge07;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ImageIcon;
import javax.swing.ToolTipManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.IconTextField;
import net.runelite.client.ui.components.materialtabs.MaterialTab;
import net.runelite.client.ui.components.materialtabs.MaterialTabGroup;
import net.runelite.client.util.LinkBrowser;

/**
 * Side panel with two tabs: approved rank-ups, and members (click a member for
 * details). All update methods must be called on the Swing thread.
 */
class Norge07Panel extends PluginPanel
{
	private static final Color MUTED = ColorScheme.LIGHT_GRAY_COLOR;
	private static final Color NOTE_COLOR = new Color(240, 220, 160);
	private static final Color INACTIVE_COLOR = new Color(255, 225, 40);
	private static final Color ONLINE_COLOR = new Color(60, 220, 90);
	private static final Color IN_CLAN_ACCENT = new Color(70, 110, 160);
	private static final Color OUT_ACCENT = new Color(110, 110, 110);
	private static final Color RANK_UP_ACCENT = new Color(60, 220, 90);
	private static final Color GIVEN_ACCENT = new Color(70, 140, 220);
	private static final int ROW_HEIGHT = 40;

	private final JLabel statusLabel = new JLabel();
	private final JPanel rankUpList = new JPanel(new GridLayout(0, 1, 0, 4));
	/**
	 * The game's "changed name" icon from the friends list, for members with a previous name.
	 * A drawn stand-in is used until the plugin has loaded the game sprite.
	 */
	private static volatile ImageIcon PREVIOUS_NAME_ICON = previousNameIcon();
	private final JList<Item> memberJList = new JList<Item>(new DefaultListModel<>())
	{
		@Override
		public String getToolTipText(MouseEvent e)
		{
			return previousNameTooltip(e.getPoint());
		}
	};
	private final JLabel memberNote = new JLabel();
	/** "In the clan (n) - x online" above the search field. */
	private final JLabel memberSummary = new JLabel();
	private final JPanel listView = new JPanel(new BorderLayout(0, 4));
	private final JPanel membersContent = new JPanel(new BorderLayout());
	private final IconTextField search = new IconTextField();

	// List filters
	private static final int FILTER_ALL = 0;
	private static final int FILTER_ONLINE = 1;
	private static final int FILTER_INACTIVE = 2;
	private static final int FILTER_DAYS = 3;
	private static final int FILTER_SAME_DISCORD = 4;
	private final JComboBox<String> filterBox = new JComboBox<>(new String[]{
		"All members", "Online now", "Inactive (marked yellow)", "Not seen for ... days", "Same Discord user"});
	private final JSpinner daysSpinner = new JSpinner(new SpinnerNumberModel(30, 1, 3650, 1));
	private final JLabel daysLabel = new JLabel("days or more");
	private MaterialTab rankUpTab;
	private MaterialTabGroup tabs;
	private JPanel display;
	/** Shown instead of the tabs when the logged-in account is not in 07Norge. */
	private final JLabel notInClanLabel = new JLabel();
	private String notInClan;
	private MaterialTab membersTab;

	/** Member shown in the details view, by {@link Names#key(String)}; null shows the list. */
	private String detailKey;
	/** Where the list was scrolled to before opening a member. */
	private Point listScroll;

	private Map<String, String> clanNames = Collections.emptyMap();
	private Map<String, String> titles = Collections.emptyMap();
	private Map<String, MemberInfo> infos = Collections.emptyMap();
	private Map<String, String> lastSeen = Collections.emptyMap();
	private Set<String> ignoredKeys = Collections.emptySet();
	private Set<String> online = Collections.emptySet();
	private int inactiveDays = 30;
	private int membersSignature;
	/** Turns a discord.com link into one that opens in the Discord app (via the bot). */
	private final Function<String, String> appLink;
	/** Opens the edit window for a member (name, what the bot knows or null). */
	private final BiConsumer<String, MemberInfo> onEdit;
	/** False when the bot says this staff member may not edit members. */
	private boolean canEdit = true;

	Norge07Panel(Runnable onRefresh, Function<String, String> appLink, BiConsumer<String, MemberInfo> onEdit)
	{
		this.appLink = appLink;
		this.onEdit = onEdit;
		setLayout(new BorderLayout(0, 8));
		setBorder(new EmptyBorder(10, 10, 10, 10));

		JPanel header = new JPanel(new BorderLayout(0, 6));
		JLabel title = new JLabel("07Norge Staff");
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		header.add(title, BorderLayout.NORTH);

		statusLabel.setFont(FontManager.getRunescapeSmallFont());
		statusLabel.setForeground(MUTED);
		header.add(statusLabel, BorderLayout.CENTER);

		JButton refresh = new JButton("Refresh");
		refresh.setFocusPainted(false);
		refresh.addActionListener(e -> onRefresh.run());
		header.add(refresh, BorderLayout.SOUTH);

		display = new JPanel(new BorderLayout());
		tabs = new MaterialTabGroup(display);
		tabs.setLayout(new GridLayout(1, 0, 6, 0));
		tabs.setBorder(new EmptyBorder(4, 0, 6, 0));

		membersTab = new MaterialTab("Members", tabs, buildMembersTab());
		rankUpTab = new MaterialTab("Rank-ups", tabs, buildRankUpTab());
		tabs.addTab(membersTab);
		tabs.addTab(rankUpTab);
		tabs.select(membersTab);

		JPanel top = new JPanel(new BorderLayout());
		top.add(header, BorderLayout.NORTH);
		top.add(tabs, BorderLayout.SOUTH);
		notInClanLabel.setFont(FontManager.getRunescapeSmallFont());
		notInClanLabel.setForeground(MUTED);
		notInClanLabel.setBorder(new EmptyBorder(10, 0, 0, 0));
		notInClanLabel.setVisible(false);
		top.add(notInClanLabel, BorderLayout.CENTER);

		add(top, BorderLayout.NORTH);
		add(display, BorderLayout.CENTER);

		update("Not connected", Collections.emptyMap(), Collections.emptyMap());
		rebuildMembers();
	}

	private JComponent buildRankUpTab()
	{
		JPanel panel = new JPanel(new BorderLayout());
		panel.add(rankUpList, BorderLayout.NORTH);
		return panel;
	}

	private JComponent buildMembersTab()
	{
		search.setIcon(IconTextField.Icon.SEARCH);
		search.setPreferredSize(new Dimension(PANEL_WIDTH - 20, 30));
		search.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		search.setHoverBackgroundColor(ColorScheme.DARK_GRAY_HOVER_COLOR);
		// Filter on every change: typing, pasting or deleting.
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				onSearchChanged();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				onSearchChanged();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				onSearchChanged();
			}
		});
		search.addClearListener(this::onSearchChanged);

		// A JList only draws the rows on screen, so hundreds of members stay fast.
		memberJList.setCellRenderer(new MemberRenderer());
		ToolTipManager.sharedInstance().registerComponent(memberJList);
		memberJList.setFixedCellHeight(ROW_HEIGHT);
		memberJList.setFixedCellWidth(PANEL_WIDTH - 20);
		memberJList.setBackground(ColorScheme.DARK_GRAY_COLOR);
		memberJList.setSelectionModel(new DefaultListSelectionModel()
		{
			@Override
			public void setSelectionInterval(int index0, int index1)
			{
				// Rows open on click instead of being selected.
			}

			@Override
			public void addSelectionInterval(int index0, int index1)
			{
			}
		});
		MouseAdapter mouse = new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				Item item = itemAt(e.getPoint());
				if (item != null && !item.header)
				{
					showDetails(item.key);
				}
			}

			@Override
			public void mouseMoved(MouseEvent e)
			{
				Item item = itemAt(e.getPoint());
				memberJList.setCursor(item != null && !item.header
					? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
			}
		};
		memberJList.addMouseListener(mouse);
		memberJList.addMouseMotionListener(mouse);

		memberNote.setFont(FontManager.getRunescapeSmallFont());
		memberNote.setForeground(MUTED);
		memberNote.setBorder(new EmptyBorder(0, 0, 4, 0));

		filterBox.setToolTipText("Filter the member list");
		filterBox.setFocusable(false);
		filterBox.addActionListener(e ->
		{
			boolean days = filterBox.getSelectedIndex() == FILTER_DAYS;
			daysSpinner.getParent().setVisible(days);
			listView.revalidate();
			rebuildMembers();
		});
		daysSpinner.setToolTipText("Show members not seen for at least this many days");
		daysSpinner.addChangeListener(e -> rebuildMembers());
		daysLabel.setFont(FontManager.getRunescapeSmallFont());
		daysLabel.setForeground(MUTED);

		JPanel daysRow = new JPanel(new BorderLayout(6, 0));
		daysRow.add(daysSpinner, BorderLayout.WEST);
		daysRow.add(daysLabel, BorderLayout.CENTER);

		memberSummary.setFont(FontManager.getRunescapeBoldFont());
		memberSummary.setBorder(new EmptyBorder(0, 2, 2, 0));
		// Text before measuring, so the row gets its full height.
		memberSummary.setText("In the clan");
		daysRow.setBorder(new EmptyBorder(4, 0, 0, 0));
		daysRow.setVisible(false);

		// BoxLayout so the hidden days row takes no space.
		JPanel controls = new JPanel();
		controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
		for (JComponent c : new JComponent[]{memberSummary, search, filterBox, daysRow})
		{
			c.setAlignmentX(Component.LEFT_ALIGNMENT);
			// The days row is hidden at this point, so measure the spinner instead.
			int height = c == daysRow ? 4 + daysSpinner.getPreferredSize().height : c.getPreferredSize().height;
			c.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
			if (c == search || c == filterBox)
			{
				controls.add(Box.createVerticalStrut(4));
			}
			controls.add(c);
		}

		JPanel center = new JPanel(new BorderLayout(0, 0));
		center.add(memberNote, BorderLayout.NORTH);
		center.add(memberJList, BorderLayout.CENTER);
		listView.add(controls, BorderLayout.NORTH);
		listView.add(center, BorderLayout.CENTER);
		membersContent.add(listView, BorderLayout.CENTER);
		return membersContent;
	}

	private Item itemAt(Point point)
	{
		int index = memberJList.locationToIndex(point);
		if (index < 0 || !memberJList.getCellBounds(index, index).contains(point))
		{
			return null;
		}
		return memberJList.getModel().getElementAt(index);
	}

	private void onSearchChanged()
	{
		rebuildMembers();
	}

	// ---------------------------------------------------------------------
	// Rank-ups tab

	void update(String status, Map<String, PendingRankUp> pending, Map<String, String> currentTitles)
	{
		statusLabel.setText(html(escape(status)));
		rankUpTab.setText(pending.isEmpty() ? "Rank-ups" : "Rank-ups (" + pending.size() + ")");
		rankUpList.removeAll();

		if (pending.isEmpty())
		{
			JLabel empty = new JLabel(html("No approved rank-ups waiting."));
			empty.setForeground(MUTED);
			rankUpList.add(empty);
		}

		for (Map.Entry<String, PendingRankUp> entry : pending.entrySet())
		{
			PendingRankUp rankUp = entry.getValue();
			boolean inClan = currentTitles.containsKey(entry.getKey());
			// Without the member list (logged out) we cannot tell who is missing.
			boolean missing = !inClan && !currentTitles.isEmpty();
			String current = currentTitles.get(entry.getKey());
			boolean done = Names.sameRank(current, rankUp.getTargetRank());

			String state;
			if (done)
			{
				state = rankUp.isRestore() ? "Given back in game" : "Given in game – not reported yet";
			}
			else if (rankUp.isRestore())
			{
				state = "Rejoined – give back saved rank (now: " + (current == null ? "?" : current) + ")";
			}
			else if (inClan)
			{
				state = "Now: " + (current == null ? "?" : current);
			}
			else if (missing)
			{
				state = "Not in the clan";
			}
			else
			{
				state = "You are logged out";
			}

			String approvedBy = rankUp.getApprovedBy() != null && rankUp.getApprovedBy().getDiscordName() != null
				? rankUp.getApprovedBy().getDiscordName()
				: "?";

			// Green = should get a rank (same as in the member list), blue = given, red = not in the clan.
			JPanel row = card(done ? GIVEN_ACCENT : missing ? ColorScheme.PROGRESS_ERROR_COLOR : RANK_UP_ACCENT);
			JLabel label = new JLabel(html(
				"<b>" + escape(rankUp.getRsn()) + "</b> → " + escape(rankUp.getTargetRank())
					+ "<br><font color='" + (missing ? "#ff6b6b" : "#a0a0a0") + "'>" + escape(state) + "</font><font color='#a0a0a0'>"
					+ "<br>" + (rankUp.isRestore() ? "Saved by " : "Approved by ") + escape(approvedBy) + "</font>"));
			label.setFont(FontManager.getRunescapeSmallFont());
			label.setForeground(Color.WHITE);
			row.add(label, BorderLayout.CENTER);
			rankUpList.add(row);
		}

		rankUpList.revalidate();
		rankUpList.repaint();
	}

	// ---------------------------------------------------------------------
	// Members tab

	void updateMembers(Map<String, String> clanNames, Map<String, String> titles, Map<String, MemberInfo> infos,
		Map<String, String> lastSeen, Set<String> online, int inactiveDays, Set<String> ignoredKeys)
	{
		int signature = Objects.hash(clanNames, titles, infos, lastSeen, online, inactiveDays, ignoredKeys);
		if (signature == membersSignature)
		{
			return;
		}
		this.ignoredKeys = ignoredKeys;
		membersSignature = signature;
		this.clanNames = clanNames;
		this.titles = titles;
		this.infos = infos;
		this.lastSeen = lastSeen;
		this.online = online;
		this.inactiveDays = inactiveDays;
		rebuildMembers();
		if (detailKey != null)
		{
			renderDetails();
		}
	}

	private void updateSummary(boolean loggedIn)
	{
		if (!loggedIn)
		{
			memberSummary.setText("Known by the bot (" + infos.size() + ")");
			return;
		}
		int onlineCount = 0;
		for (String key : clanNames.keySet())
		{
			if (online.contains(key))
			{
				onlineCount++;
			}
		}
		// Online is only known while logged in; the saved clan list has none.
		memberSummary.setText(onlineCount == 0
			? "In the clan (" + clanNames.size() + ")"
			: html("In the clan (" + clanNames.size() + ") - <font color='#3cdc5a'>" + onlineCount + " online</font>"));
	}

	/** True when the member passes the chosen filter (search text is checked separately). */
	private boolean passesFilter(int mode, String key)
	{
		switch (mode)
		{
			case FILTER_ONLINE:
				return online.contains(key);
			case FILTER_INACTIVE:
				return notSeenFor(key, inactiveDays);
			case FILTER_DAYS:
				// The chosen number of days or more.
				return notSeenFor(key, (Integer) daysSpinner.getValue());
			default:
				return true;
		}
	}

	/** Not online and last seen at least {@code days} days ago. Staff ranks are left out, as in the highlight. */
	private boolean notSeenFor(String key, int days)
	{
		if (online.contains(key) || ignoredKeys.contains(key))
		{
			return false;
		}
		Long since = daysSince(key);
		return since != null && since >= days;
	}

	private void rebuildMembers()
	{
		String filter = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
		boolean loggedIn = !clanNames.isEmpty();
		int mode = Math.max(0, filterBox.getSelectedIndex());
		updateSummary(loggedIn);

		List<String> inClan = new ArrayList<>();
		for (Map.Entry<String, String> entry : clanNames.entrySet())
		{
			if (matches(filter, entry.getValue(), infos.get(entry.getKey())) && passesFilter(mode, entry.getKey()))
			{
				inClan.add(entry.getKey());
			}
		}
		inClan.sort((a, b) -> clanNames.get(a).compareToIgnoreCase(clanNames.get(b)));
		if (mode == FILTER_INACTIVE || mode == FILTER_DAYS)
		{
			// Longest gone first.
			inClan.sort(Comparator.comparing((String k) -> daysSince(k), Comparator.nullsLast(Comparator.reverseOrder())));
		}

		if (mode == FILTER_SAME_DISCORD)
		{
			rebuildSameDiscord(filter, loggedIn);
			return;
		}

		List<String> notInClan = new ArrayList<>();
		for (Map.Entry<String, MemberInfo> entry : infos.entrySet())
		{
			// With a filter on, only members in the clan are shown (when logged in).
			boolean shown = loggedIn ? mode == FILTER_ALL : passesFilter(mode, entry.getKey());
			if (shown && !clanNames.containsKey(entry.getKey()) && matches(filter, entry.getValue().getRsn(), entry.getValue()))
			{
				notInClan.add(entry.getKey());
			}
		}
		notInClan.sort((a, b) -> infos.get(a).getRsn().compareToIgnoreCase(infos.get(b).getRsn()));

		// A new model in one go: the list only draws the rows that are on screen.
		DefaultListModel<Item> model = new DefaultListModel<>();
		String note;
		if (loggedIn)
		{
			note = null;
			String label = mode == FILTER_ALL ? "In the clan" : String.valueOf(filterBox.getSelectedItem())
				.replace("...", String.valueOf(daysSpinner.getValue())).replace(" (marked yellow)", " (" + inactiveDays + "+ days)");
			if (mode != FILTER_ALL)
			{
				model.addElement(Item.header(label + " (" + inClan.size() + ")", false));
			}
			for (String key : inClan)
			{
				model.addElement(memberItem(key, clanNames.get(key), titles.get(key), infos.get(key), true));
			}
			if (mode == FILTER_ALL)
			{
				model.addElement(Item.header("Not in the clan right now (" + notInClan.size() + ")", true));
			}
		}
		else
		{
			note = "Log in to see who is in the clan. Showing everyone the bot knows about.";
			if (mode != FILTER_ALL)
			{
				model.addElement(Item.header(String.valueOf(filterBox.getSelectedItem())
					.replace("...", String.valueOf(daysSpinner.getValue())) + " (" + notInClan.size() + ")", false));
			}
		}
		for (String key : notInClan)
		{
			MemberInfo info = infos.get(key);
			model.addElement(memberItem(key, info.getRsn(), null, info, false));
		}

		memberNote.setText(note == null ? "" : html(escape(note)));
		memberNote.setVisible(note != null);
		memberJList.setModel(model);
		listView.revalidate();
		listView.repaint();
	}

	/**
	 * Clan members linked to the same Discord user, grouped under that user. Includes unverified links
	 * (from rank-up applications), since applying for several characters is worth seeing too.
	 * Characters that are not in the clan (left, or not seen in the clan list) are left out.
	 */
	private void rebuildSameDiscord(String filter, boolean loggedIn)
	{
		Map<String, List<String>> byDiscord = new LinkedHashMap<>();
		// Only characters that are in the clan right now; leavers never form a group.
		for (String key : clanNames.keySet())
		{
			MemberInfo info = infos.get(key);
			if (info == null || info.getDiscordId() == null)
			{
				continue;
			}
			byDiscord.computeIfAbsent(info.getDiscordId(), k -> new ArrayList<>()).add(key);
		}
		List<List<String>> groups = new ArrayList<>();
		for (List<String> group : byDiscord.values())
		{
			if (group.size() < 2)
			{
				continue;
			}
			boolean hit = false;
			for (String key : group)
			{
				MemberInfo info = infos.get(key);
				hit |= matches(filter, clanNames.get(key), info);
			}
			if (hit)
			{
				group.sort(String::compareTo);
				groups.add(group);
			}
		}
		groups.sort((a, b) -> discordName(a.get(0)).compareToIgnoreCase(discordName(b.get(0))));

		DefaultListModel<Item> model = new DefaultListModel<>();
		boolean first = true;
		for (List<String> group : groups)
		{
			int unverified = 0;
			for (String key : group)
			{
				if (!Boolean.TRUE.equals(infos.get(key).getDiscordVerified()))
				{
					unverified++;
				}
			}
			model.addElement(Item.header(discordName(group.get(0)) + " (" + group.size() + " characters"
				+ (unverified > 0 ? ", " + unverified + " unverified" : "") + ")", !first));
			first = false;
			for (String key : group)
			{
				model.addElement(memberItem(key, clanNames.get(key), titles.get(key), infos.get(key), true));
			}
		}
		String note = !loggedIn
			? "Log in to see who is in the clan."
			: groups.isEmpty()
			? "No Discord user is linked to more than one character in the clan."
			: "Discord users linked to more than one character in the clan. Unverified links come from rank-up applications, not /link.";
		memberNote.setText(html(escape(note)));
		memberNote.setVisible(true);
		memberJList.setModel(model);
		listView.revalidate();
		listView.repaint();
	}

	private String discordName(String key)
	{
		MemberInfo info = infos.get(key);
		return info == null || info.getDiscordName() == null ? "?" : info.getDiscordName();
	}

	private static boolean matches(String filter, String name, MemberInfo info)
	{
		if (filter.isEmpty())
		{
			return true;
		}
		if (name != null && name.toLowerCase(Locale.ROOT).contains(filter))
		{
			return true;
		}
		if (info == null)
		{
			return false;
		}
		if (info.getDiscordName() != null && info.getDiscordName().toLowerCase(Locale.ROOT).contains(filter))
		{
			return true;
		}
		if (info.getPreviousNames() != null)
		{
			for (String previous : info.getPreviousNames())
			{
				if (previous.toLowerCase(Locale.ROOT).contains(filter))
				{
					return true;
				}
			}
		}
		return false;
	}

	/** Builds the text of one list row up front, so drawing it is cheap. */
	private Item memberItem(String key, String name, String currentRank, MemberInfo info, boolean inClan)
	{
		StringBuilder top = new StringBuilder(name);
		int notes = info == null || info.getNotes() == null ? 0 : info.getNotes().size();

		String rankText = inClan ? (currentRank == null ? "?" : currentRank)
			: info != null && info.getRank() != null ? info.getRank() : "";
		StringBuilder sub = new StringBuilder(rankText);
		if (info == null || info.getDiscordId() == null)
		{
			sub.append(rankText.isEmpty() ? "" : " · ").append("no Discord");
		}

		boolean isOnline = online.contains(key);
		Long days = daysSince(key);
		if (isOnline)
		{
			sub.append(" · online");
		}
		else if (days != null)
		{
			sub.append(" · ").append(days <= 0 ? "seen today" : days == 1 ? "seen yesterday" : "seen " + days + "d ago");
		}
		boolean inactive = !isOnline && days != null && days >= inactiveDays && !ignoredKeys.contains(key);

		Color subColor = inactive ? INACTIVE_COLOR : isOnline ? ONLINE_COLOR : MUTED;
		Item item = Item.member(key, top.toString(), sub.toString(), subColor, notes > 0, inClan);
		List<String> previous = info == null ? null : info.getPreviousNames();
		if (previous != null && !previous.isEmpty())
		{
			if (previous.size() == 1)
			{
				item.previous = "Previous name: " + previous.get(0);
			}
			else
			{
				StringBuilder tip = new StringBuilder("<html>Previous names:");
				for (String p : previous)
				{
					tip.append("<br>").append(escape(p));
				}
				item.previous = tip.append("</html>").toString();
			}
		}
		return item;
	}

	/** "Previous name: …" when the mouse is over a member's name or the icon after it, else null. */
	private String previousNameTooltip(Point point)
	{
		Item item = itemAt(point);
		if (item == null || item.header || item.previous == null)
		{
			return null;
		}
		int index = memberJList.locationToIndex(point);
		Rectangle cell = memberJList.getCellBounds(index, index);
		int textWidth = memberJList.getFontMetrics(FontManager.getRunescapeBoldFont()).stringWidth(item.top);
		// Left accent (3) + padding (7) + name + gap (4) = where the quill starts.
		int iconX = cell.x + 10 + textWidth + 4;
		Rectangle nameAndIcon = new Rectangle(cell.x, cell.y,
			iconX + PREVIOUS_NAME_ICON.getIconWidth() + 3 - cell.x, cell.height / 2 + 2);
		return nameAndIcon.contains(point) ? item.previous : null;
	}

	/** Called with the game sprite once it is loaded. Swing thread. */
	static void setPreviousNameIcon(BufferedImage image)
	{
		if (image != null)
		{
			PREVIOUS_NAME_ICON = new ImageIcon(image);
		}
	}

	private static ImageIcon previousNameIcon()
	{
		BufferedImage img = new BufferedImage(11, 11, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		// Feather vane
		int[] xs = {10, 7, 3, 2, 5};
		int[] ys = {0, 1, 5, 8, 6};
		g.setColor(new Color(225, 225, 225));
		g.fillPolygon(xs, ys, xs.length);
		g.setColor(new Color(90, 90, 90));
		g.drawPolygon(xs, ys, xs.length);
		// Shaft and nib
		g.setColor(new Color(70, 60, 50));
		g.drawLine(10, 0, 1, 10);
		g.dispose();
		return new ImageIcon(img);
	}

	private Long daysSince(String key)
	{
		String date = lastSeen.get(key);
		if (date == null)
		{
			return null;
		}
		try
		{
			return ChronoUnit.DAYS.between(LocalDate.parse(date), LocalDate.now(ZoneOffset.UTC));
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
	}

	void setCanEdit(boolean value)
	{
		if (value == canEdit)
		{
			return;
		}
		canEdit = value;
		if (detailKey != null)
		{
			renderDetails();
		}
	}

	private void showDetails(String key)
	{
		JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
		listScroll = scroll == null ? null : scroll.getViewport().getViewPosition();
		detailKey = key;
		renderDetails();
		if (scroll != null)
		{
			SwingUtilities.invokeLater(() -> scroll.getViewport().setViewPosition(new Point(0, 0)));
		}
	}

	private boolean connected = true;
	private final JLabel notConnected = new JLabel();

	/** Hides the member list (and shows how to connect) while the plugin is not connected to the clan bot. */
	/**
	 * Turns the panel off while the logged-in account is not in 07Norge.
	 * clanName is the other clan's name, "" for an account without a clan, or null to turn the panel back on.
	 */
	void setNotInClan(String clanName)
	{
		if (java.util.Objects.equals(clanName, notInClan))
		{
			return;
		}
		notInClan = clanName;
		boolean off = clanName != null;
		if (off)
		{
			String where = clanName.isEmpty() ? "This account is not in a clan."
				: "This account is in the clan <b>" + escape(clanName) + "</b>.";
			notInClanLabel.setText(html("<b><font color='#ffffff'>Not in 07Norge</font></b><br>" + where
				+ "<br>The plugin is turned off until you log in on an account in 07Norge."));
		}
		notInClanLabel.setVisible(off);
		tabs.setVisible(!off);
		display.setVisible(!off);
		revalidate();
		repaint();
	}

	void setConnected(boolean value)
	{
		if (value == connected)
		{
			return;
		}
		connected = value;
		membersContent.removeAll();
		if (value)
		{
			membersSignature = 0;
			detailKey = null;
			membersContent.add(listView, BorderLayout.CENTER);
		}
		else
		{
			notConnected.setText(html("Connect to the clan bot to see members: paste your token "
				+ "(from <b>/plugin-token hent</b> in Discord) in the plugin settings."));
			notConnected.setFont(FontManager.getRunescapeSmallFont());
			notConnected.setForeground(MUTED);
			notConnected.setVerticalAlignment(SwingConstants.TOP);
			membersContent.add(notConnected, BorderLayout.NORTH);
		}
		membersContent.revalidate();
		membersContent.repaint();
	}

	private void showList()
	{
		detailKey = null;
		membersContent.removeAll();
		membersContent.add(listView, BorderLayout.CENTER);
		membersContent.revalidate();
		membersContent.repaint();
		JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
		Point back = listScroll;
		if (scroll != null && back != null)
		{
			SwingUtilities.invokeLater(() -> scroll.getViewport().setViewPosition(back));
		}
	}

	private void renderDetails()
	{
		String key = detailKey;
		boolean inClan = clanNames.containsKey(key);
		MemberInfo info = infos.get(key);
		String name = inClan ? clanNames.get(key) : info != null ? info.getRsn() : key;

		JPanel view = new JPanel(new BorderLayout(0, 6));
		JPanel top = new JPanel(new BorderLayout(6, 0));
		top.add(smallButton("← Back", this::showList), BorderLayout.WEST);
		JLabel title = new JLabel(name);
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		top.add(title, BorderLayout.CENTER);
		if (canEdit)
		{
			top.add(smallButton("Edit", () -> onEdit.accept(name, infos.get(key))), BorderLayout.EAST);
		}
		view.add(top, BorderLayout.NORTH);

		JPanel card = card(inClan ? IN_CLAN_ACCENT : OUT_ACCENT);
		card.add(details(name, inClan ? titles.get(key) : null, info, inClan), BorderLayout.CENTER);
		view.add(card, BorderLayout.CENTER);

		membersContent.removeAll();
		membersContent.add(view, BorderLayout.CENTER);
		membersContent.revalidate();
		membersContent.repaint();
	}

	/** One line in the member list: a section header or a member. */
	private static final class Item
	{
		final String key;
		final String top;
		final String sub;
		final Color subColor;
		final boolean notes;
		final boolean inClan;
		final boolean header;
		final boolean separator;
		/** Tooltip text for the previous-name quill, or null. */
		String previous;

		private Item(String key, String top, String sub, Color subColor, boolean notes, boolean inClan,
			boolean header, boolean separator)
		{
			this.key = key;
			this.top = top;
			this.sub = sub;
			this.subColor = subColor;
			this.notes = notes;
			this.inClan = inClan;
			this.header = header;
			this.separator = separator;
		}

		static Item header(String text, boolean separator)
		{
			return new Item(null, text, null, null, false, false, true, separator);
		}

		static Item member(String key, String top, String sub, Color subColor, boolean notes, boolean inClan)
		{
			return new Item(key, top, sub, subColor, notes, inClan, false, false);
		}
	}

	/** Draws list rows with plain labels (no HTML), reused for every row. */
	private static final class MemberRenderer implements ListCellRenderer<Item>
	{
		private final JPanel row = new JPanel(new GridLayout(2, 1));
		private final JLabel top = new JLabel();
		private final JLabel sub = new JLabel();
		private final JLabel header = new JLabel();
		private final javax.swing.border.Border inClanBorder = rowBorder(IN_CLAN_ACCENT);
		private final javax.swing.border.Border outBorder = rowBorder(OUT_ACCENT);
		private final javax.swing.border.Border headerBorder = new EmptyBorder(10, 0, 4, 0);
		private final javax.swing.border.Border separatorBorder = BorderFactory.createCompoundBorder(
			new EmptyBorder(6, 0, 0, 0),
			BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(2, 0, 0, 0, ColorScheme.MEDIUM_GRAY_COLOR),
				new EmptyBorder(4, 0, 0, 0)));

		MemberRenderer()
		{
			row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			top.setFont(FontManager.getRunescapeBoldFont());
			// The quill goes after the name, like in the game's friends list.
			top.setHorizontalTextPosition(SwingConstants.LEFT);
			top.setIconTextGap(4);
			sub.setFont(FontManager.getRunescapeSmallFont());
			row.add(top);
			row.add(sub);
			header.setFont(FontManager.getRunescapeBoldFont());
			header.setForeground(Color.WHITE);
			header.setOpaque(true);
			header.setBackground(ColorScheme.DARK_GRAY_COLOR);
			header.setVerticalAlignment(SwingConstants.BOTTOM);
		}

		private static javax.swing.border.Border rowBorder(Color accent)
		{
			return BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 3, 0, ColorScheme.DARK_GRAY_COLOR),
				BorderFactory.createCompoundBorder(
					BorderFactory.createMatteBorder(0, 3, 0, 0, accent),
					new EmptyBorder(2, 7, 2, 5)));
		}

		@Override
		public java.awt.Component getListCellRendererComponent(JList<? extends Item> list, Item item, int index,
			boolean isSelected, boolean cellHasFocus)
		{
			if (item.header)
			{
				header.setText(item.top);
				header.setBorder(item.separator ? separatorBorder : headerBorder);
				return header;
			}
			row.setBorder(item.inClan ? inClanBorder : outBorder);
			top.setText(item.top);
			top.setForeground(Color.WHITE);
			top.setIcon(item.previous != null ? PREVIOUS_NAME_ICON : null);
			sub.setText(item.sub);
			sub.setForeground(item.subColor);
			return row;
		}
	}

	private JPanel details(String name, String currentRank, MemberInfo info, boolean inClan)
	{
		JPanel panel = new JPanel();
		panel.setOpaque(false);
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		panel.setBorder(new EmptyBorder(6, 0, 0, 0));

		// Discord
		if (info != null && info.getDiscordId() != null)
		{
			String discordName = escape(info.getDiscordName() == null ? "?" : info.getDiscordName());
			String unverified = Boolean.TRUE.equals(info.getDiscordVerified()) ? "" : " <font color='#a0a0a0'>(unverified)</font>";
			if (info.getDiscordId().matches("\\d{15,21}"))
			{
				panel.add(linkLine("Discord", discordName, unverified, "Open the profile in the Discord app",
					() -> LinkBrowser.browse(appLink.apply("https://discord.com/users/" + info.getDiscordId()))));
			}
			else
			{
				panel.add(detailLine("Discord", discordName + unverified));
			}
			panel.add(linkLine("ID", escape(info.getDiscordId()), "", "Click to copy the ID",
				() -> Toolkit.getDefaultToolkit().getSystemClipboard()
					.setContents(new StringSelection(info.getDiscordId()), null)));
		}
		else
		{
			panel.add(detailLine("Discord", "<font color='#a0a0a0'>not linked (/medlem koble)</font>"));
		}

		// Entry on the clan's separate 07Modge Discord server
		if (info != null && info.getChannelUrl() != null)
		{
			panel.add(linkLine("07Modge", "Open entry", "", "Open the member's 07Modge entry in the Discord app",
				() -> LinkBrowser.browse(appLink.apply(info.getChannelUrl()))));
		}
		else
		{
			panel.add(detailLine("07Modge", "<font color='#a0a0a0'>not set (/medlem modge)</font>"));
		}

		// Ranks
		if (inClan)
		{
			panel.add(detailLine("Rank in game", escape(currentRank == null ? "?" : currentRank)));
		}
		String key = Names.key(name);
		String seen = seenText(key, false);
		panel.add(detailLine("Last seen", seen != null ? seen
			: "<font color='#a0a0a0'>unknown (open the clan member list with the Last seen column)</font>"));
		// Saved rank only matters when it differs from the rank in game, or for members not in the clan now.
		boolean savedDiffers = info != null && info.getRank() != null
			&& (!inClan || currentRank == null || !Names.sameRank(info.getRank(), currentRank));
		if (savedDiffers)
		{
			String date = info.getRankUpdatedAt() != null && info.getRankUpdatedAt().length() >= 10
				? info.getRankUpdatedAt().substring(0, 10) : "";
			String source = sourceText(info.getRankSource());
			panel.add(detailLine("Saved rank", escape(info.getRank())
				+ " <font color='#a0a0a0'>(" + escape(source) + (date.isEmpty() ? "" : ", " + date) + ")</font>"));
		}
		else if (!inClan)
		{
			panel.add(detailLine("Saved rank", "<font color='#a0a0a0'>none yet (given back if they rejoin)</font>"));
		}

		// Notes
		List<MemberNotes.Note> notes = info == null || info.getNotes() == null ? Collections.emptyList() : info.getNotes();
		if (info != null && info.getPreviousNames() != null && !info.getPreviousNames().isEmpty())
		{
			List<String> escaped = new ArrayList<>();
			for (String p : info.getPreviousNames())
			{
				escaped.add(escape(p));
			}
			panel.add(detailLine(info.getPreviousNames().size() == 1 ? "Previous name" : "Previous names",
				info.getPreviousNames().size() == 1 ? escaped.get(0) : "<br>" + String.join("<br>", escaped)));
		}
		if (notes.isEmpty())
		{
			panel.add(detailLine("Notes", "<font color='#a0a0a0'>none (/notat legg-til)</font>"));
		}
		else
		{
			panel.add(detailLine("Notes", ""));
			for (MemberNotes.Note note : notes)
			{
				String author = note.getAuthor() != null && note.getAuthor().getDiscordName() != null
					? note.getAuthor().getDiscordName() : "?";
				String date = note.getCreatedAt() != null && note.getCreatedAt().length() >= 10
					? note.getCreatedAt().substring(0, 10) : "";
				JLabel line = new JLabel(html("<font color='#f0dca0'>•</font> " + escape(note.getText())
					+ " <font color='#a0a0a0'>– " + escape(author) + " " + date + "</font>"));
				line.setFont(FontManager.getRunescapeSmallFont());
				line.setForeground(NOTE_COLOR);
				line.setBorder(new EmptyBorder(1, 6, 1, 0));
				panel.add(line);
			}
		}
		return panel;
	}

	private static String sourceText(String source)
	{
		if ("rankup".equals(source))
		{
			return "rank-up";
		}
		if ("manual".equals(source))
		{
			return "changed in game";
		}
		if ("command".equals(source))
		{
			return "set in Discord";
		}
		if ("roster".equals(source))
		{
			return "from clan list";
		}
		return source == null ? "?" : source;
	}

	/**
	 * "Online" or how long since the member was seen, coloured yellow when
	 * inactive. Null if unknown. {@code compact} gives "34d ago" instead of a date.
	 */
	private String seenText(String key, boolean compact)
	{
		if (online.contains(key))
		{
			return "<font color='#3cdc5a'>online</font>";
		}
		String date = lastSeen.get(key);
		if (date == null)
		{
			return null;
		}
		long days;
		try
		{
			days = ChronoUnit.DAYS.between(LocalDate.parse(date), LocalDate.now(ZoneOffset.UTC));
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
		String ago = days <= 0 ? "today" : days == 1 ? "yesterday" : days + (compact ? "d ago" : " days ago");
		String text = compact ? "seen " + ago : ago + " (" + date + ")";
		return days >= inactiveDays && !ignoredKeys.contains(key) ? "<font color='#ffe128'>" + text + "</font>" : text;
	}

	// ---------------------------------------------------------------------
	// Small UI helpers

	private static JPanel card(Color accent)
	{
		JPanel row = new JPanel(new BorderLayout());
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createCompoundBorder(
				new EmptyBorder(0, 0, 4, 0),
				BorderFactory.createMatteBorder(0, 3, 0, 0, accent)),
			new EmptyBorder(5, 7, 5, 5)));
		row.setAlignmentX(LEFT_ALIGNMENT);
		return row;
	}

	private static JComponent sectionHeader(String text, boolean separator)
	{
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeBoldFont());
		label.setForeground(Color.WHITE);
		label.setAlignmentX(LEFT_ALIGNMENT);
		label.setBorder(separator
			? BorderFactory.createCompoundBorder(
				new EmptyBorder(10, 0, 0, 0),
				BorderFactory.createCompoundBorder(
					BorderFactory.createMatteBorder(2, 0, 0, 0, ColorScheme.MEDIUM_GRAY_COLOR),
					new EmptyBorder(6, 0, 6, 0)))
			: new EmptyBorder(0, 0, 6, 0));
		return label;
	}

	private static JComponent mutedLine(String text)
	{
		JLabel label = new JLabel(html(escape(text)));
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(MUTED);
		label.setAlignmentX(LEFT_ALIGNMENT);
		label.setBorder(new EmptyBorder(0, 0, 6, 0));
		return label;
	}

	private static JComponent detailLine(String label, String valueHtml)
	{
		JLabel line = new JLabel(html("<font color='#a0a0a0'>" + escape(label) + ":</font> " + valueHtml));
		line.setFont(FontManager.getRunescapeSmallFont());
		line.setForeground(Color.WHITE);
		line.setBorder(new EmptyBorder(1, 0, 1, 0));
		line.setAlignmentX(LEFT_ALIGNMENT);
		return line;
	}

	/** A detail line whose value is a link: underlined, hand cursor, runs {@code action} on click. */
	private static JComponent linkLine(String label, String linkHtml, String afterHtml, String tooltip, Runnable action)
	{
		JLabel line = new JLabel(html("<font color='#a0a0a0'>" + escape(label) + ":</font> <font color='#7aa7ff'><u>"
			+ linkHtml + "</u></font>" + afterHtml));
		line.setFont(FontManager.getRunescapeSmallFont());
		line.setForeground(Color.WHITE);
		line.setBorder(new EmptyBorder(1, 0, 1, 0));
		line.setAlignmentX(LEFT_ALIGNMENT);
		line.setToolTipText(tooltip);
		line.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		line.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					action.run();
				}
			}
		});
		return line;
	}

	private static JButton smallButton(String text, Runnable action)
	{
		JButton button = new JButton(text);
		button.setFont(FontManager.getRunescapeSmallFont());
		button.setFocusPainted(false);
		button.setMargin(new java.awt.Insets(1, 6, 1, 6));
		button.addActionListener(e -> action.run());
		return button;
	}

	private static String html(String body)
	{
		return "<html><body style='width:160px'>" + body + "</body></html>";
	}

	private static String escape(String text)
	{
		if (text == null)
		{
			return "";
		}
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
