package com.norge07;

import java.util.List;
import lombok.Data;

/**
 * Staff notes about one member, from GET /notes. Written in Discord with /notat.
 */
@Data
public class MemberNotes
{
	private String rsn;
	private List<Note> notes;

	@Data
	public static class Note
	{
		private String text;
		private PendingRankUp.DiscordUser author;
		private String createdAt;
	}
}
