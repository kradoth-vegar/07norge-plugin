package com.norge07;

import java.awt.Rectangle;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.util.Text;

/**
 * The "Set rank for &lt;name&gt;:" window that opens when you click a member's
 * rank in Clan Settings → Members.
 */
@Slf4j
final class RankPopup
{
	private static final String TITLE_PREFIX = "set rank for ";
	/** Components checked first; the one that held the popup last time is tried before these. */
	private static final int[] CANDIDATES = {
		InterfaceID.ClansMembers.POPUP,
		InterfaceID.ClansMembers.COMMENT,
		InterfaceID.ClansMembers.DROPDOWN_CONTAINER,
	};
	/** Only used until we know where the popup lives; after that we never scan the whole window. */
	private static final long FULL_SCAN_INTERVAL_MS = 1000;

	private static int cachedComponent = -1;
	private static long lastFullScan;

	final String memberName;
	final Rectangle titleBounds;
	final List<Widget> texts;

	private RankPopup(String memberName, Rectangle titleBounds, List<Widget> texts)
	{
		this.memberName = memberName;
		this.titleBounds = titleBounds;
		this.texts = texts;
	}

	/**
	 * Finds the open rank popup, or null when none is open. Must be called on
	 * the client thread.
	 */
	static RankPopup find(Client client)
	{
		if (cachedComponent != -1)
		{
			RankPopup popup = fromComponent(client, cachedComponent);
			if (popup != null)
			{
				return popup;
			}
		}
		for (int component : CANDIDATES)
		{
			RankPopup popup = fromComponent(client, component);
			if (popup != null)
			{
				return popup;
			}
		}

		// Not found where expected: look through the whole member window now and then,
		// and remember which part of it holds the popup. Once known, no more full scans
		// (they read every text in the window and made scrolling stutter).
		if (cachedComponent != -1)
		{
			return null;
		}
		long now = System.currentTimeMillis();
		if (now - lastFullScan < FULL_SCAN_INTERVAL_MS)
		{
			return null;
		}
		lastFullScan = now;
		Widget root = client.getWidget(InterfaceID.ClansMembers.UNIVERSE);
		if (root == null || root.isHidden())
		{
			return null;
		}
		List<Widget> all = MemberListOverlay.textChildren(root);
		for (Widget widget : all)
		{
			if (titleName(widget) != null)
			{
				cachedComponent = topLevelComponent(widget);
				log.debug("Rank popup found in component {}", cachedComponent);
				return build(widget, all);
			}
		}
		return null;
	}

	/** The option in the popup that matches {@code rank}, or null. */
	Widget option(String rank)
	{
		int left = titleBounds.x - 30;
		int right = titleBounds.x + titleBounds.width + 30;
		for (Widget widget : texts)
		{
			Rectangle b = widget.getBounds();
			if (b == null || b.y <= titleBounds.y)
			{
				continue;
			}
			int centerX = (int) b.getCenterX();
			if (centerX < left || centerX > right)
			{
				continue;
			}
			if (Names.sameRank(widget.getText(), rank))
			{
				return widget;
			}
		}
		return null;
	}

	private static RankPopup fromComponent(Client client, int component)
	{
		Widget container = client.getWidget(component);
		if (container == null || container.isHidden())
		{
			return null;
		}
		List<Widget> texts = MemberListOverlay.textChildren(container);
		for (Widget widget : texts)
		{
			if (titleName(widget) != null)
			{
				return build(widget, texts);
			}
		}
		return null;
	}

	private static RankPopup build(Widget title, List<Widget> texts)
	{
		return new RankPopup(titleName(title), title.getBounds(), texts);
	}

	/** "Set rank for Tobbe Bobbe:" → "Tobbe Bobbe", otherwise null. */
	static String titleName(Widget widget)
	{
		String text = Text.removeTags(widget.getText()).replace(' ', ' ').trim();
		if (!text.toLowerCase(Locale.ROOT).startsWith(TITLE_PREFIX))
		{
			return null;
		}
		String name = text.substring(TITLE_PREFIX.length()).trim();
		if (name.endsWith(":"))
		{
			name = name.substring(0, name.length() - 1).trim();
		}
		return name.isEmpty() ? null : name;
	}

	/** The child of the window's root that contains {@code widget}. */
	private static int topLevelComponent(Widget widget)
	{
		Widget current = widget;
		while (current.getParent() != null && current.getParent().getId() != InterfaceID.ClansMembers.UNIVERSE)
		{
			current = current.getParent();
		}
		return current.getId();
	}
}
