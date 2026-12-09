# 07Norge Staff

RuneLite plugin for the OSRS clan **07Norge**. It connects the clan's Discord bot with the clan member list in game, so the clan staff can see who should be ranked up, keep track of members, and more.

**The plugin never changes ranks or does anything in game by itself.** It only reads what is on screen and highlights it; staff click as normal.

## Features

- **Approved rank-ups:** members whose rank-up was approved in Discord are highlighted in green in *Clan Settings → Members* (when the Rank column is shown), with the rank they should get. In the rank menu, the right rank is highlighted in green. When the rank is given, the plugin tells the bot so the application is closed in Discord.
- **Saved ranks:** the bot remembers every member's rank, so members who were kicked for inactivity and rejoin are shown with the rank they should get back.
- **Inactive members:** with the *Last seen* and *Expel* columns shown, members not seen for 30 days or more are highlighted in yellow (staff ranks excluded).
- **Side panel:** a searchable member list with Discord user, 07Modge entry, last seen, previous names and staff notes, and a list of rank-ups waiting. Click the Discord name or the 07Modge entry to open it in the Discord app.
- **Name changes:** previous names come from the clan's Wise Old Man group.
- **Chat log (on by default, can be turned off):** sends the clan chat to a Discord channel chosen by the staff. Nothing is posted until a channel is chosen with `/chatlogg`.
- **Discord linking:** members run `/link` in Discord and type a code in clan chat; the plugin of a staff member who is online confirms it.

## Setup (clan staff)

1. In the clan's Discord, run `/plugin-token hent` and copy the key (starts with `kb_`).
2. In RuneLite, open the settings for **07Norge Staff**:
   - paste the key into **Token**
   - check that **Connect to clan bot** is on (it is on by default)
3. The side panel should say **Connected as &lt;your Discord name&gt;**.

The plugin talks to the clan's own server (`discbot.vegarvedaa.no`), which is not controlled or verified by the RuneLite developers; RuneLite shows a warning about this when the plugin is installed. Nothing is sent until a token is entered, and the connection can be turned off with **Connect to clan bot**.

## What is sent to the clan bot

Only when **Connect to clan bot** is on, and only for the clan set in the plugin settings (the staff member must be logged in to that clan):

- the clan member list as shown in *Clan Settings* (names, ranks, join dates), at most every two minutes when it changes
- *last seen* dates read from the member list, and today's date for members in clan chat
- rank changes the staff member makes or sees in the member list, and which rank-ups are done
- `!link <code>` messages typed in clan chat, so members can link their Discord account
- clan chat and clan broadcasts, while **Send clan chat to Discord** is on (on by default)

Each request carries the staff member's personal key from `/plugin-token hent`. The data is used only by the clan's Discord bot and its staff panel.

## Development

Requires JDK 11 or newer.

```bash
./gradlew run      # starts RuneLite in developer mode with the plugin loaded
./gradlew test     # unit tests
```
