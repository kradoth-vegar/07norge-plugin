package com.norge07;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Name and rank matching rules from the API contract.
 */
final class Names
{
	// Compiled once: these run for every row on screen, every frame.
	private static final Pattern TAGS = Pattern.compile("<[^>]*>");
	private static final Pattern SPACES = Pattern.compile(" +");

	private Names()
	{
	}

	/**
	 * Removes RuneScape markup such as {@code <col=ff0000>} and {@code <img=2>}.
	 */
	static String stripTags(String text)
	{
		if (text == null)
		{
			return "";
		}
		return text.indexOf('<') < 0 ? text : TAGS.matcher(text).replaceAll("");
	}

	/**
	 * Key used to compare RSNs: case-insensitive, and space, '_', '-' and
	 * non-breaking space are treated as the same character.
	 */
	static String key(String rsn)
	{
		if (rsn == null)
		{
			return "";
		}
		String s = stripTags(rsn)
			.replace(' ', ' ')
			.replace('_', ' ')
			.replace('-', ' ')
			.trim()
			.toLowerCase(Locale.ROOT);
		return s.contains("  ") ? SPACES.matcher(s).replaceAll(" ") : s;
	}

	static boolean sameRank(String a, String b)
	{
		if (a == null || b == null)
		{
			return false;
		}
		return stripTags(a).trim().equalsIgnoreCase(stripTags(b).trim());
	}
}
