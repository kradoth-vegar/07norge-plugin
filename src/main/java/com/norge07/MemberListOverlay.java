package com.norge07;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Area;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.tooltip.Tooltip;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import net.runelite.client.util.Text;

/**
 * Draws on top of Clan Settings → Members: marks members whose approved rank
 * has not been given yet, and marks the approved rank in the rank menu.
 */
class MemberListOverlay extends Overlay
{
	private static final int ROW_PADDING = 1;
	/**
	 * While searching in the member list, the game rebuilds the list as you type, and some frames show it
	 * half built (rows or the Rank header missing). Marks that vanish for less than this are kept, so they
	 * do not blink.
	 */
	private static final long HOLD_MS = 250;

	/** A rank-up mark drawn on a row: kept for HOLD_MS if the row is missing for a moment. */
	private static final class Mark
	{
		final Rectangle row;
		final Rectangle nameColumn;
		final Rectangle rankCell;
		final String target;
		final long seenAt;

		Mark(Rectangle row, Rectangle nameColumn, Rectangle rankCell, String target, long seenAt)
		{
			this.row = row;
			this.nameColumn = nameColumn;
			this.rankCell = rankCell;
			this.target = target;
			this.seenAt = seenAt;
		}
	}

	private final Map<String, Mark> recentMarks = new HashMap<>();
	private long rankViewSeenAt;
	/** Dates in the Last seen column look like "6-Dec-2026". */
	private static final DateTimeFormatter LAST_SEEN_FORMAT = DateTimeFormatter.ofPattern("d-MMM-uuuu", Locale.ENGLISH);
	private static final int MAX_NOTES_IN_TOOLTIP = 5;

	private final Client client;
	private final Norge07Plugin plugin;
	private final Norge07Config config;
	private final TooltipManager tooltipManager;

	@Inject
	MemberListOverlay(Client client, Norge07Plugin plugin, Norge07Config config, TooltipManager tooltipManager)
	{
		super(plugin);
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.tooltipManager = tooltipManager;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_HIGH);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (plugin.isNotInClan())
		{
			return null;
		}
		Widget nameColumn = client.getWidget(InterfaceID.ClansMembers.NAME);
		if (nameColumn == null || nameColumn.isHidden())
		{
			return null;
		}

		Widget scroll = client.getWidget(InterfaceID.ClansMembers.SCROLLCONTENTS);
		Rectangle viewport = scroll != null && !scroll.isHidden() ? scroll.getBounds() : nameColumn.getBounds();
		if (viewport == null || viewport.isEmpty())
		{
			return null;
		}

		graphics.setFont(FontManager.getRunescapeSmallFont());
		Point mouse = client.getMouseCanvasPosition();
		Widget dropdown = client.getWidget(InterfaceID.ClansMembers.DROPDOWN_CONTAINER);
		RankPopup popup = RankPopup.find(client);
		boolean dropdownOpen = popup != null || (dropdown != null && !dropdown.isHidden());

		Shape oldClip = graphics.getClip();
		// Never draw over the column chooser menu (the list that opens from a column header).
		Area clip = new Area(viewport);
		for (int id : new int[]{InterfaceID.ClansMembers.DROPDOWN_BOX, InterfaceID.ClansMembers.DROPDOWN_SCROLLBAR})
		{
			Widget menu = client.getWidget(id);
			Rectangle menuBounds = menu == null || menu.isHidden() ? null : menu.getBounds();
			if (menuBounds != null && !menuBounds.isEmpty())
			{
				clip.subtract(new Area(menuBounds));
			}
		}
		graphics.setClip(clip);
		// Yellow (inactive) only in the Last seen + Expel view; rank-ups only when the Rank column is shown.
		boolean inactiveView = columnShown("last seen") && columnShown("expel");
		long now = System.currentTimeMillis();
		boolean rankView = columnShown("rank");
		if (rankView)
		{
			rankViewSeenAt = now;
		}
		else if (now - rankViewSeenAt < HOLD_MS)
		{
			// The Rank header can be missing for a frame while the list is rebuilt.
			rankView = true;
		}
		Map<String, Mark> drawnNow = new HashMap<>();
		String tooltip = null;
		List<Widget> rankCells = null;
		List<LastSeen> lastSeen = config.highlightInactive() || config.showTooltip() ? lastSeenCells(viewport) : null;
		for (Widget row : textChildren(nameColumn))
		{
			Rectangle bounds = row.getBounds();
			if (bounds == null || !viewport.intersects(bounds))
			{
				continue;
			}

			String name = Text.removeTags(row.getText()).trim();
			Rectangle rowRect = new Rectangle(
				bounds.x - ROW_PADDING,
				bounds.y - ROW_PADDING,
				viewport.x + viewport.width - bounds.x,
				bounds.height + ROW_PADDING * 2);

			PendingRankUp rankUp = plugin.pendingFor(name);
			boolean pending = config.highlightMembers() && rankView && popup == null && rankUp != null
				&& plugin.needsRankChange(name);

			LastSeen seen = lastSeen == null ? null : lastSeenAtRow(lastSeen, bounds);
			if (seen != null && seen.unavailable())
			{
				// The game shows "Not available": use the date the plugin has tracked, if any.
				seen = fromTracked(seen.bounds, plugin.knownLastSeen(name));
			}
			if (config.highlightInactive() && inactiveView && popup == null && seen != null
				&& seen.days >= config.inactiveDays() && !plugin.hasIgnoredRank(name))
			{
				// A pending rank-up takes the whole row; then only the date is marked.
				drawInactive(graphics, pending ? seen.bounds : rowRect);
			}

			// Rows are not marked while the rank window is open, so they never cover it.
			if (pending)
			{
				if (rankCells == null)
				{
					rankCells = new ArrayList<>();
					addColumnCells(InterfaceID.ClansMembers.COLUMN1, rankCells);
					addColumnCells(InterfaceID.ClansMembers.COLUMN2, rankCells);
				}
				Rectangle rankCell = findRankCell(rankCells, bounds, plugin.currentTitle(name));
				drawRow(graphics, rowRect, nameColumn.getBounds(), rankCell, rankUp.getTargetRank());
				drawnNow.put(name, new Mark(rowRect, nameColumn.getBounds(), rankCell, rankUp.getTargetRank(), now));
			}

			MemberNotes notes = config.showNotes() ? plugin.notesFor(name) : null;
			if (notes != null && popup == null)
			{
				drawNoteIcon(graphics, row, name, nameColumn.getBounds());
			}

			if (config.showTooltip() && !dropdownOpen && mouse != null && rowRect.contains(mouse.getX(), mouse.getY()))
			{
				tooltip = buildTooltip(name, rankUp, notes, seen);
			}
		}
		// Marks missing for just a moment (the list is being rebuilt) are drawn where they last were.
		if (config.highlightMembers() && popup == null)
		{
			for (Map.Entry<String, Mark> entry : recentMarks.entrySet())
			{
				Mark mark = entry.getValue();
				if (drawnNow.containsKey(entry.getKey()) || now - mark.seenAt >= HOLD_MS || overlapsAny(mark.row, drawnNow))
				{
					continue;
				}
				drawRow(graphics, mark.row, mark.nameColumn, mark.rankCell, mark.target);
				drawnNow.put(entry.getKey(), mark);
			}
		}
		recentMarks.clear();
		recentMarks.putAll(drawnNow);
		graphics.setClip(oldClip);

		if (tooltip != null)
		{
			tooltipManager.add(new Tooltip(tooltip));
		}

		if (config.highlightDropdown() && popup != null)
		{
			renderPopup(graphics, popup);
		}
		return null;
	}

	private static boolean overlapsAny(Rectangle rect, Map<String, Mark> marks)
	{
		for (Mark mark : marks.values())
		{
			if (mark.row.intersects(rect))
			{
				return true;
			}
		}
		return false;
	}

	private void addColumnCells(int componentId, List<Widget> out)
	{
		Widget column = client.getWidget(componentId);
		if (column != null && !column.isHidden())
		{
			out.addAll(textChildren(column));
		}
	}

	/** True when one of the two column headers shows {@code text} (e.g. "rank", "last seen", "expel"). */
	private boolean columnShown(String text)
	{
		return headerSays(client, InterfaceID.ClansMembers.HEADER1, text)
			|| headerSays(client, InterfaceID.ClansMembers.HEADER2, text);
	}

	/**
	 * The cell on the same row as {@code rowBounds} that shows the member's
	 * current rank, or null if the rank column is not shown.
	 */
	private static Rectangle findRankCell(List<Widget> cells, Rectangle rowBounds, String currentRank)
	{
		if (currentRank == null)
		{
			return null;
		}
		int centerY = (int) rowBounds.getCenterY();
		for (Widget cell : cells)
		{
			Rectangle b = cell.getBounds();
			if (b == null || b.height <= 0 || Math.abs((int) b.getCenterY() - centerY) > b.height / 2 + 2)
			{
				continue;
			}
			if (Names.sameRank(cell.getText(), currentRank))
			{
				return b;
			}
		}
		return null;
	}

	private void drawRow(Graphics2D graphics, Rectangle rowRect, Rectangle nameColumnBounds, Rectangle rankCell, String targetRank)
	{
		Color color = config.wrongRankColor();
		graphics.setColor(withAlpha(color, Math.min(color.getAlpha(), 45)));
		graphics.fill(rowRect);
		graphics.setColor(color);
		graphics.setStroke(new BasicStroke(1));
		graphics.drawRect(rowRect.x, rowRect.y, rowRect.width - 1, rowRect.height - 1);

		String label = "→ " + targetRank;
		FontMetrics fm = graphics.getFontMetrics();
		int textWidth = fm.stringWidth(label);
		int baseline = rowRect.y + (rowRect.height + fm.getAscent() - fm.getDescent()) / 2;

		if (rankCell != null)
		{
			// Cover the current rank with the approved one.
			int boxWidth = Math.max(rankCell.width, textWidth + 8);
			int boxX = (int) rankCell.getCenterX() - boxWidth / 2;
			graphics.setColor(new Color(0, 0, 0, 230));
			graphics.fillRect(boxX, rowRect.y + 1, boxWidth, rowRect.height - 2);
			graphics.setColor(color);
			graphics.drawString(label, (int) rankCell.getCenterX() - textWidth / 2, baseline);
			return;
		}

		// Rank column not shown: put "→ Ruby" at the right edge of the name column instead.
		int right = nameColumnBounds != null ? nameColumnBounds.x + nameColumnBounds.width : rowRect.x + rowRect.width;
		int x = right - textWidth - 4;
		graphics.setColor(new Color(0, 0, 0, 200));
		graphics.fillRect(x - 3, rowRect.y + 1, textWidth + 6, rowRect.height - 2);
		graphics.setColor(color);
		graphics.drawString(label, x, baseline);
	}

	private void renderPopup(Graphics2D graphics, RankPopup popup)
	{
		PendingRankUp rankUp = plugin.pendingFor(popup.memberName);
		if (rankUp == null || !plugin.needsRankChange(popup.memberName))
		{
			return;
		}

		Color color = config.correctRankColor();
		Widget match = popup.option(rankUp.getTargetRank());
		Rectangle visible = match != null ? scrollViewport(match) : null;

		if (match != null && isVisibleIn(match.getBounds(), visible))
		{
			Rectangle optionRect = rowBackground(match);
			graphics.setColor(withAlpha(color, Math.min(color.getAlpha(), 70)));
			graphics.fill(optionRect);
			graphics.setColor(color);
			graphics.setStroke(new BasicStroke(2));
			graphics.draw(optionRect);
			return;
		}

		// The approved rank is scrolled out of view: show it above the window title instead.
		String label = "Give: " + rankUp.getTargetRank() + (match != null ? " (scroll)" : "");
		FontMetrics fm = graphics.getFontMetrics();
		int width = fm.stringWidth(label) + 8;
		int height = fm.getHeight() + 4;
		Rectangle title = popup.titleBounds;
		int x = (int) title.getCenterX() - width / 2;
		int y = title.y - height - 4;
		graphics.setColor(new Color(0, 0, 0, 220));
		graphics.fillRect(x, y, width, height);
		graphics.setColor(color);
		graphics.drawRect(x, y, width - 1, height - 1);
		graphics.drawString(label, x + 4, y + fm.getAscent() + 2);
	}

	/**
	 * The area of the list row that {@code option} is on: the row's background
	 * rectangle (a sibling covering the middle of the option's text). The text
	 * itself is indented, so its own bounds are only used as a fallback.
	 */
	private static Rectangle rowBackground(Widget option)
	{
		Rectangle text = option.getBounds();
		int cx = (int) text.getCenterX();
		int cy = (int) text.getCenterY();
		Rectangle best = null;
		Widget parent = option.getParent();
		if (parent != null)
		{
			for (Widget[] group : new Widget[][]{parent.getDynamicChildren(), parent.getStaticChildren()})
			{
				if (group == null)
				{
					continue;
				}
				for (Widget sibling : group)
				{
					if (sibling == null || sibling.isHidden() || sibling.getType() != WidgetType.RECTANGLE)
					{
						continue;
					}
					Rectangle b = sibling.getBounds();
					if (b != null && b.contains(cx, cy) && b.height <= text.height * 3 && (best == null || b.width > best.width))
					{
						best = b;
					}
				}
			}
		}
		if (best == null)
		{
			best = text;
		}
		return new Rectangle(best.x, best.y, best.width - 1, best.height - 1);
	}

	/**
	 * The visible area of the scrolling list that {@code widget} is in: the
	 * nearest ancestor whose content is taller than itself. Null if the widget
	 * is not in a scrolling list.
	 */
	private static Rectangle scrollViewport(Widget widget)
	{
		Widget current = widget.getParent();
		while (current != null)
		{
			if (current.getScrollHeight() > current.getHeight())
			{
				return current.getBounds();
			}
			current = current.getParent();
		}
		return null;
	}

	/** True when the vertical middle of {@code bounds} is inside {@code viewport} (or there is no viewport). */
	private static boolean isVisibleIn(Rectangle bounds, Rectangle viewport)
	{
		if (bounds == null)
		{
			return false;
		}
		if (viewport == null)
		{
			return true;
		}
		int centerY = (int) bounds.getCenterY();
		return centerY >= viewport.y && centerY <= viewport.y + viewport.height;
	}

	/** Shown in the Last seen column when the game has no date for the member. */
	private static final String NOT_AVAILABLE = "not available";

	/** One date cell in the Last seen column. */
	private static final class LastSeen
	{
		final Rectangle bounds;
		/** Days since last seen; Long.MAX_VALUE when the game shows "Not available" (treated as inactive). */
		final long days;

		LastSeen(Rectangle bounds, long days)
		{
			this.bounds = bounds;
			this.days = days;
		}

		boolean unavailable()
		{
			return days == Long.MAX_VALUE;
		}
	}

	/** A "Not available" cell given the date the plugin has tracked (YYYY-MM-DD); null if none is known. */
	private static LastSeen fromTracked(Rectangle bounds, String date)
	{
		if (date == null)
		{
			return null;
		}
		try
		{
			return new LastSeen(bounds, ChronoUnit.DAYS.between(LocalDate.parse(date), LocalDate.now()));
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
	}

	/**
	 * The dates in whichever column currently shows "Last seen" (the columns
	 * are chosen in the headers above them). Empty if no column shows it.
	 */
	private List<LastSeen> lastSeenCells(Rectangle viewport)
	{
		List<LastSeen> out = new ArrayList<>();
		int column = lastSeenColumn(client);
		if (column == -1)
		{
			return out;
		}
		Widget widget = client.getWidget(column);
		if (widget == null || widget.isHidden())
		{
			return out;
		}
		LocalDate today = LocalDate.now();
		for (Widget cell : textChildren(widget))
		{
			Rectangle b = cell.getBounds();
			// Only rows on screen: the list can have 500 members and this runs every frame.
			if (b == null || !viewport.intersects(b))
			{
				continue;
			}
			LocalDate date = parseDateCached(cell.getText());
			if (date != null)
			{
				out.add(new LastSeen(b, ChronoUnit.DAYS.between(date, today)));
			}
			else if (cell.getText() != null && NOT_AVAILABLE.equalsIgnoreCase(Text.removeTags(cell.getText()).trim()))
			{
				// No date in the game: the row uses the date the plugin has tracked instead (see render).
				out.add(new LastSeen(b, Long.MAX_VALUE));
			}
		}
		return out;
	}

	/** Parsed Last seen texts; null value = not a date (e.g. a world number). Avoids parsing every frame. */
	private final Map<String, LocalDate> dateCache = new HashMap<>();

	private LocalDate parseDateCached(String raw)
	{
		if (raw == null)
		{
			return null;
		}
		if (dateCache.containsKey(raw))
		{
			return dateCache.get(raw);
		}
		LocalDate date;
		try
		{
			date = LocalDate.parse(Text.removeTags(raw).trim(), LAST_SEEN_FORMAT);
		}
		catch (DateTimeParseException e)
		{
			date = null;
		}
		if (dateCache.size() > 5000)
		{
			dateCache.clear();
		}
		dateCache.put(raw, date);
		return date;
	}

	/** COLUMN1 or COLUMN2, whichever the headers say shows "Last seen", or -1. */
	static int lastSeenColumn(Client client)
	{
		if (headerSays(client, InterfaceID.ClansMembers.HEADER1, "last seen"))
		{
			return InterfaceID.ClansMembers.COLUMN1;
		}
		if (headerSays(client, InterfaceID.ClansMembers.HEADER2, "last seen"))
		{
			return InterfaceID.ClansMembers.COLUMN2;
		}
		return -1;
	}

	/**
	 * Member name → last seen date for every row in the Last seen column, if
	 * the member list is open and shows that column. Must run on the client thread.
	 */
	static Map<String, LocalDate> readLastSeenColumn(Client client)
	{
		Map<String, LocalDate> out = new HashMap<>();
		Widget nameColumn = client.getWidget(InterfaceID.ClansMembers.NAME);
		if (nameColumn == null || nameColumn.isHidden())
		{
			return out;
		}
		int column = lastSeenColumn(client);
		Widget widget = column == -1 ? null : client.getWidget(column);
		if (widget == null || widget.isHidden())
		{
			return out;
		}
		// Name rows by their vertical middle, built once (not once per date cell).
		java.util.TreeMap<Integer, Widget> namesByY = new java.util.TreeMap<>();
		for (Widget row : textChildren(nameColumn))
		{
			Rectangle nb = row.getBounds();
			if (nb != null && nb.height > 0)
			{
				namesByY.put((int) nb.getCenterY(), row);
			}
		}
		for (Widget cell : textChildren(widget))
		{
			Rectangle b = cell.getBounds();
			if (b == null)
			{
				continue;
			}
			LocalDate date = parseDateStatic(cell.getText());
			if (date == null)
			{
				continue;
			}
			Widget nameRow = nearestRow(namesByY, (int) b.getCenterY(), b.height / 2 + 2);
			if (nameRow != null)
			{
				String name = Text.removeTags(nameRow.getText()).replace(' ', ' ').trim();
				if (!name.isEmpty())
				{
					out.put(name, date);
				}
			}
		}
		return out;
	}

	private static Widget nearestRow(java.util.TreeMap<Integer, Widget> rows, int y, int maxDistance)
	{
		Map.Entry<Integer, Widget> below = rows.floorEntry(y);
		Map.Entry<Integer, Widget> above = rows.ceilingEntry(y);
		Map.Entry<Integer, Widget> best = below == null ? above
			: above == null ? below
			: (y - below.getKey() <= above.getKey() - y ? below : above);
		return best != null && Math.abs(best.getKey() - y) <= maxDistance ? best.getValue() : null;
	}

	/** Shared cache of parsed Last seen texts (null = not a date), used from the game tick. */
	private static final Map<String, LocalDate> STATIC_DATE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
	private static final LocalDate NOT_A_DATE = LocalDate.MIN;

	private static LocalDate parseDateStatic(String raw)
	{
		if (raw == null)
		{
			return null;
		}
		LocalDate cached = STATIC_DATE_CACHE.get(raw);
		if (cached == null)
		{
			try
			{
				cached = LocalDate.parse(Text.removeTags(raw).trim(), LAST_SEEN_FORMAT);
			}
			catch (DateTimeParseException e)
			{
				cached = NOT_A_DATE;
			}
			if (STATIC_DATE_CACHE.size() > 5000)
			{
				STATIC_DATE_CACHE.clear();
			}
			STATIC_DATE_CACHE.put(raw, cached);
		}
		return cached == NOT_A_DATE ? null : cached;
	}

	private static boolean headerSays(Client client, int componentId, String text)
	{
		Widget header = client.getWidget(componentId);
		if (header == null || header.isHidden())
		{
			return false;
		}
		for (Widget w : textChildren(header))
		{
			if (Text.removeTags(w.getText()).trim().toLowerCase(Locale.ROOT).contains(text))
			{
				return true;
			}
		}
		return false;
	}

	private static LastSeen lastSeenAtRow(List<LastSeen> cells, Rectangle rowBounds)
	{
		int centerY = (int) rowBounds.getCenterY();
		for (LastSeen cell : cells)
		{
			if (Math.abs((int) cell.bounds.getCenterY() - centerY) <= cell.bounds.height / 2 + 2)
			{
				return cell;
			}
		}
		return null;
	}

	private void drawInactive(Graphics2D graphics, Rectangle area)
	{
		Color color = config.inactiveColor();
		graphics.setColor(withAlpha(color, Math.min(color.getAlpha(), 40)));
		graphics.fill(area);
		graphics.setColor(color);
		graphics.setStroke(new BasicStroke(1));
		graphics.drawRect(area.x, area.y, area.width - 1, area.height - 1);
	}

	/** A small note symbol right after the member's name. */
	private void drawNoteIcon(Graphics2D graphics, Widget row, String name, Rectangle nameColumnBounds)
	{
		Rectangle b = row.getBounds();
		FontMetrics fm = graphics.getFontMetrics();
		int textWidth = fm.stringWidth(name);
		// The name is centred in its column in the clan member list.
		int textLeft = b.x + Math.max(0, (b.width - textWidth) / 2);
		int x = Math.min(textLeft + textWidth + 4, nameColumnBounds.x + nameColumnBounds.width - 10);
		int y = b.y + (b.height - 10) / 2;
		graphics.setColor(new Color(0, 0, 0, 180));
		graphics.fillRect(x - 1, y - 1, 10, 12);
		graphics.setColor(new Color(240, 220, 160));
		graphics.fillRect(x, y, 8, 10);
		graphics.setColor(new Color(90, 70, 40));
		graphics.drawLine(x + 2, y + 3, x + 5, y + 3);
		graphics.drawLine(x + 2, y + 5, x + 5, y + 5);
		graphics.drawLine(x + 2, y + 7, x + 4, y + 7);
	}

	private String buildTooltip(String name, PendingRankUp rankUp, MemberNotes notes, LastSeen seen)
	{
		DiscordLink link = plugin.linkFor(name);
		List<String> lines = new ArrayList<>();
		if (rankUp != null)
		{
			lines.add((rankUp.isRestore() ? "Saved rank (rejoined): " : "Approved rank: ") + rankUp.getTargetRank());
			if (rankUp.getApprovedBy() != null && rankUp.getApprovedBy().getDiscordName() != null)
			{
				lines.add((rankUp.isRestore() ? "Saved by: " : "Approved by: ") + rankUp.getApprovedBy().getDiscordName());
			}
		}
		String discordName = rankUp != null && rankUp.getDiscordName() != null
			? rankUp.getDiscordName()
			: link != null ? link.getDiscordName() : null;
		if (discordName != null)
		{
			boolean verified = link != null && Boolean.TRUE.equals(link.getVerified())
				&& (rankUp == null || rankUp.getDiscordId() == null || rankUp.getDiscordId().equals(link.getDiscordId()));
			lines.add("Discord: " + discordName + (verified ? "" : " (unverified)"));
		}
		List<String> previous = plugin.previousNames(name);
		if (!previous.isEmpty())
		{
			if (previous.size() == 1)
			{
				lines.add("Previous name: " + shorten(previous.get(0), 30));
			}
			else
			{
				lines.add("Previous names:");
				for (String p : previous.subList(0, Math.min(5, previous.size())))
				{
					lines.add("  " + shorten(p, 30));
				}
			}
		}
		if (seen != null && seen.days >= config.inactiveDays())
		{
			lines.add("<col=ffe128>Last seen " + seen.days + " days ago</col>");
		}
		if (notes != null)
		{
			lines.add("<col=f0dca0>Notes:</col>");
			List<MemberNotes.Note> list = notes.getNotes();
			int start = Math.max(0, list.size() - MAX_NOTES_IN_TOOLTIP);
			for (MemberNotes.Note note : list.subList(start, list.size()))
			{
				String author = note.getAuthor() != null && note.getAuthor().getDiscordName() != null
					? note.getAuthor().getDiscordName() : "?";
				String date = note.getCreatedAt() != null && note.getCreatedAt().length() >= 10
					? note.getCreatedAt().substring(0, 10) : "";
				lines.add("- " + shorten(note.getText(), 60) + " <col=a0a0a0>(" + author + " " + date + ")</col>");
			}
			if (start > 0)
			{
				lines.add("<col=a0a0a0>+" + start + " older in Discord (/notat vis)</col>");
			}
		}
		return lines.isEmpty() ? null : String.join("</br>", lines);
	}

	private static String shorten(String text, int max)
	{
		if (text == null)
		{
			return "";
		}
		// Tooltip text is markup: keep notes from breaking it.
		String clean = text.replace("<", "(").replace(">", ")");
		return clean.length() <= max ? clean : clean.substring(0, max - 3) + "...";
	}

	/**
	 * The row in the member list's name column that contains the canvas
	 * y-coordinate {@code y}, or null.
	 */
	static Widget nameWidgetAtY(Client client, int y)
	{
		Widget nameColumn = client.getWidget(InterfaceID.ClansMembers.NAME);
		if (nameColumn == null || nameColumn.isHidden() || y < 0)
		{
			return null;
		}
		Widget best = null;
		int bestDistance = Integer.MAX_VALUE;
		for (Widget row : textChildren(nameColumn))
		{
			Rectangle b = row.getBounds();
			if (b == null || b.height <= 0)
			{
				continue;
			}
			int distance = Math.abs((int) b.getCenterY() - y);
			if (distance <= b.height / 2 + 2 && distance < bestDistance)
			{
				best = row;
				bestDistance = distance;
			}
		}
		return best;
	}

	/** All descendants of {@code root} that have text, in display order. */
	static List<Widget> textChildren(Widget root)
	{
		List<Widget> out = new ArrayList<>();
		collect(root, out, 0);
		return out;
	}

	private static void collect(Widget widget, List<Widget> out, int depth)
	{
		if (widget == null || widget.isHidden() || depth > 6)
		{
			return;
		}
		String text = widget.getText();
		if (text != null && !Text.removeTags(text).trim().isEmpty())
		{
			out.add(widget);
		}
		addAll(widget.getDynamicChildren(), out, depth);
		addAll(widget.getStaticChildren(), out, depth);
		addAll(widget.getNestedChildren(), out, depth);
	}

	private static void addAll(Widget[] children, List<Widget> out, int depth)
	{
		if (children == null)
		{
			return;
		}
		for (Widget child : children)
		{
			collect(child, out, depth + 1);
		}
	}

	private static Color withAlpha(Color color, int alpha)
	{
		return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
	}
}
