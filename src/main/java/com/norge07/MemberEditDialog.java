package com.norge07;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * A separate window for editing what the bot knows about one member: the Discord link,
 * the 07Modge entry and staff notes. Every change is sent to the bot straight away.
 */
class MemberEditDialog extends JDialog
{
	private static final Color MUTED = new Color(165, 165, 165);
	private static final Color ERROR = new Color(255, 110, 90);
	private static final Color OK = new Color(60, 220, 90);
	private static final int MAX_NOTE = 200;
	private static final int WIDTH = 340;

	private final RankApiClient api;
	private final Runnable onChanged;
	private final String rsn;
	private MemberInfo info;

	private final JTextField discordField = new JTextField();
	private final JLabel discordNow = new JLabel();
	private final JTextField modgeField = new JTextField();
	private final JTextArea noteArea = new JTextArea(3, 20);
	private final JLabel noteCount = new JLabel();
	private final JPanel notesList = new JPanel();
	private final JLabel status = new JLabel(" ");
	private final List<JButton> buttons = new ArrayList<>();

	MemberEditDialog(Window owner, String rsn, MemberInfo info, RankApiClient api, Runnable onChanged)
	{
		super(owner, "Edit " + rsn, ModalityType.MODELESS);
		this.api = api;
		this.onChanged = onChanged;
		this.rsn = rsn;
		this.info = info;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		JPanel content = new JPanel();
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setBorder(new EmptyBorder(10, 10, 10, 10));
		content.setBackground(ColorScheme.DARK_GRAY_COLOR);

		JLabel title = new JLabel(rsn);
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		put(content, title);

		put(content, section("Discord user ID"));
		put(content, fieldRow(discordField, button("Save", this::saveDiscord)));
		discordNow.setFont(FontManager.getRunescapeSmallFont());
		put(content, discordNow);
		put(content, hint("Right-click the user in Discord → Copy User ID. Empty + Save removes the link. "
			+ "A link set here counts as confirmed and gives the rank role."));

		put(content, section("07Modge entry"));
		put(content, fieldRow(modgeField, button("Save", this::saveModge)));
		put(content, hint("Right-click the entry on 07Modge → Copy Link. Empty + Save removes it."));

		put(content, section("Notes"));
		notesList.setLayout(new BoxLayout(notesList, BoxLayout.Y_AXIS));
		notesList.setOpaque(false);
		put(content, notesList);
		noteArea.setLineWrap(true);
		noteArea.setWrapStyleWord(true);
		noteArea.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				updateCount();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				updateCount();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				updateCount();
			}
		});
		JScrollPane noteScroll = new JScrollPane(noteArea);
		noteScroll.setPreferredSize(new Dimension(WIDTH, 60));
		put(content, Box.createVerticalStrut(4));
		put(content, noteScroll);
		noteCount.setFont(FontManager.getRunescapeSmallFont());
		JPanel noteRow = new JPanel(new BorderLayout(6, 0));
		noteRow.setOpaque(false);
		noteRow.add(noteCount, BorderLayout.CENTER);
		noteRow.add(button("Add note", this::addNote), BorderLayout.EAST);
		put(content, Box.createVerticalStrut(4));
		put(content, noteRow);

		status.setFont(FontManager.getRunescapeSmallFont());
		put(content, Box.createVerticalStrut(10));
		put(content, status);

		JPanel bottom = new JPanel(new BorderLayout());
		bottom.setOpaque(false);
		JButton close = new JButton("Close");
		close.setFocusPainted(false);
		close.addActionListener(e -> dispose());
		bottom.add(close, BorderLayout.EAST);
		put(content, Box.createVerticalStrut(6));
		put(content, bottom);

		// Fixed column widths, so a long link does not make the window wider than the screen.
		discordField.setColumns(14);
		modgeField.setColumns(14);

		JScrollPane scroll = new JScrollPane(content, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
			JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		setContentPane(scroll);

		fill();
		updateCount();
		fitToContent();
		setLocationRelativeTo(owner);
	}

	/** Makes the window as large as its content, but never taller than the screen. */
	private void fitToContent()
	{
		pack();
		Rectangle screen = getGraphicsConfiguration().getBounds();
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(getGraphicsConfiguration());
		int maxHeight = screen.height - insets.top - insets.bottom - 40;
		if (getHeight() > maxHeight)
		{
			setSize(getWidth() + 20, maxHeight);
		}
	}

	// ---------------------------------------------------------------------
	// Building blocks

	private static void put(JPanel parent, JComponent component)
	{
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		parent.add(component);
	}

	private static void put(JPanel parent, Component component)
	{
		parent.add(component);
	}

	private static JLabel section(String text)
	{
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeBoldFont());
		label.setForeground(Color.WHITE);
		label.setBorder(new EmptyBorder(12, 0, 4, 0));
		return label;
	}

	private static JLabel hint(String text)
	{
		JLabel label = new JLabel(html(escape(text)));
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(MUTED);
		label.setBorder(new EmptyBorder(2, 0, 0, 0));
		return label;
	}

	private static JPanel fieldRow(JTextField field, JButton button)
	{
		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		row.add(field, BorderLayout.CENTER);
		row.add(button, BorderLayout.EAST);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		return row;
	}

	private JButton button(String text, Runnable action)
	{
		JButton button = new JButton(text);
		button.setFocusPainted(false);
		button.addActionListener(e -> action.run());
		buttons.add(button);
		return button;
	}

	/** Shows the member as the bot knows it now. */
	private void fill()
	{
		discordField.setText(info != null && info.getDiscordId() != null ? info.getDiscordId() : "");
		if (info != null && info.getDiscordId() != null)
		{
			String name = info.getDiscordName() == null ? "?" : info.getDiscordName();
			boolean verified = Boolean.TRUE.equals(info.getDiscordVerified());
			discordNow.setText(html("Linked to <b>" + escape(name) + "</b> "
				+ (verified ? "<font color='#3cdc5a'>(confirmed)</font>" : "<font color='#a0a0a0'>(unverified)</font>")));
		}
		else
		{
			discordNow.setText(html("Not linked"));
		}
		discordNow.setForeground(MUTED);
		modgeField.setText(info != null && info.getChannelUrl() != null ? info.getChannelUrl() : "");

		notesList.removeAll();
		List<MemberNotes.Note> notes = info == null || info.getNotes() == null ? new ArrayList<>() : info.getNotes();
		if (notes.isEmpty())
		{
			notesList.add(hint("No notes yet."));
		}
		for (int i = 0; i < notes.size(); i++)
		{
			MemberNotes.Note note = notes.get(i);
			int number = i + 1;
			String author = note.getAuthor() != null && note.getAuthor().getDiscordName() != null
				? note.getAuthor().getDiscordName() : "?";
			String date = note.getCreatedAt() != null && note.getCreatedAt().length() >= 10
				? note.getCreatedAt().substring(0, 10) : "";
			JLabel text = new JLabel(html(escape(note.getText() == null ? "" : note.getText())
				+ "<br><font color='#a0a0a0'>" + escape(author) + (date.isEmpty() ? "" : " · " + date) + "</font>"));
			text.setFont(FontManager.getRunescapeSmallFont());
			text.setForeground(Color.WHITE);
			JPanel row = new JPanel(new BorderLayout(6, 0));
			row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			row.setBorder(new EmptyBorder(4, 6, 4, 4));
			row.add(text, BorderLayout.CENTER);
			JButton delete = button("Delete", () -> deleteNote(number, note.getText()));
			JPanel east = new JPanel(new BorderLayout());
			east.setOpaque(false);
			east.add(delete, BorderLayout.NORTH);
			row.add(east, BorderLayout.EAST);
			row.setAlignmentX(Component.LEFT_ALIGNMENT);
			notesList.add(row);
			notesList.add(Box.createVerticalStrut(4));
		}
		notesList.revalidate();
		notesList.repaint();
	}

	private void updateCount()
	{
		int length = noteArea.getText().trim().length();
		noteCount.setText(length + " / " + MAX_NOTE);
		noteCount.setForeground(length > MAX_NOTE ? ERROR : MUTED);
	}

	// ---------------------------------------------------------------------
	// Actions

	private void saveDiscord()
	{
		String id = discordField.getText().trim();
		if (id.isEmpty())
		{
			if (info == null || info.getDiscordId() == null)
			{
				showStatus("There is no link to remove.", false);
				return;
			}
			if (!confirm("Remove the Discord link for " + rsn + "?"))
			{
				return;
			}
		}
		else if (!id.matches("\\d{15,21}"))
		{
			showStatus("A Discord user ID is a long number (17-19 digits).", false);
			return;
		}
		Map<String, Object> body = body();
		body.put("discordId", id.isEmpty() ? null : id);
		send("link", body, id.isEmpty() ? "Discord link removed." : "Discord link saved.");
	}

	private void saveModge()
	{
		String url = modgeField.getText().trim();
		if (url.startsWith("<") && url.endsWith(">"))
		{
			url = url.substring(1, url.length() - 1);
		}
		if (!url.isEmpty() && !url.matches("https://\\S{4,300}"))
		{
			showStatus("The link must start with https:// (Copy Link on the 07Modge entry).", false);
			return;
		}
		if (url.isEmpty() && (info == null || info.getChannelUrl() == null))
		{
			showStatus("There is no 07Modge link to remove.", false);
			return;
		}
		Map<String, Object> body = body();
		body.put("url", url.isEmpty() ? null : url);
		send("modge", body, url.isEmpty() ? "07Modge link removed." : "07Modge link saved.");
	}

	private void addNote()
	{
		String text = noteArea.getText().trim().replaceAll("\\s+", " ");
		if (text.isEmpty())
		{
			showStatus("Write a note first.", false);
			return;
		}
		if (text.length() > MAX_NOTE)
		{
			showStatus("A note can be at most " + MAX_NOTE + " characters.", false);
			return;
		}
		Map<String, Object> body = body();
		body.put("text", text);
		send("note", body, "Note added.");
	}

	private void deleteNote(int number, String text)
	{
		if (!confirm("Delete this note?\n\n" + text))
		{
			return;
		}
		Map<String, Object> body = body();
		body.put("number", number);
		body.put("text", text);
		send("note-delete", body, "Note deleted.");
	}

	private Map<String, Object> body()
	{
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("rsn", rsn);
		return body;
	}

	private boolean confirm(String question)
	{
		return JOptionPane.showConfirmDialog(this, question, "07Norge Staff", JOptionPane.YES_NO_OPTION)
			== JOptionPane.YES_OPTION;
	}

	private void send(String path, Map<String, Object> body, String done)
	{
		setBusy(true);
		showStatus("Saving...", true);
		api.editMember(path, body, result -> SwingUtilities.invokeLater(() ->
		{
			setBusy(false);
			if (!isDisplayable())
			{
				onChanged.run();
				return;
			}
			if (!result.ok())
			{
				showStatus(errorText(result), false);
				return;
			}
			MemberInfo updated = result.body.getMember();
			if (updated == null)
			{
				updated = new MemberInfo();
				updated.setRsn(rsn);
			}
			info = updated;
			if ("note".equals(path))
			{
				noteArea.setText("");
			}
			fill();
			showStatus(done, true);
			fitToContent();
			onChanged.run();
		}));
	}

	private static String errorText(RankApiClient.Result<?> result)
	{
		if (result.status == 0)
		{
			return "Could not reach the clan bot. Try again.";
		}
		if (result.status == 401)
		{
			return "Your token is no longer valid. Get a new one with /plugin-token in Discord.";
		}
		if (result.status == 403)
		{
			return "You don't have access to edit members. Ask an administrator.";
		}
		if (result.status == 429)
		{
			return "Too many requests. Wait a minute and try again.";
		}
		if ("not_found".equals(result.errorCode))
		{
			return "No user with that ID on the 07Norge Discord server.";
		}
		if ("too_many_notes".equals(result.errorCode))
		{
			return "This member already has the maximum number of notes. Delete some first.";
		}
		if ("changed".equals(result.errorCode))
		{
			return "The notes were changed by someone else. Close and open the window again.";
		}
		if ("too_long".equals(result.errorCode))
		{
			return "A note can be at most " + MAX_NOTE + " characters.";
		}
		return "Could not save (error " + result.status + ").";
	}

	private void setBusy(boolean busy)
	{
		for (JButton button : buttons)
		{
			button.setEnabled(!busy);
		}
	}

	private void showStatus(String text, boolean good)
	{
		status.setText(html(escape(text)));
		status.setForeground(good ? OK : ERROR);
	}

	private static String html(String body)
	{
		return "<html><body style='width:" + (WIDTH - 90) + "px'>" + body + "</body></html>";
	}

	private static String escape(String text)
	{
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
