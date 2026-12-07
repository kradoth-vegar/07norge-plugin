# 07Norge

RuneLite plugin for the OSRS clan **07Norge**. It connects the clan's Discord bot with the clan member list in game, so the clan staff can see who should be ranked up, keep track of members, and more.

**The plugin never changes ranks or does anything in game by itself.** It only reads what is on screen and highlights it; staff click as normal.

## Features

- **Approved rank-ups:** members whose rank-up was approved in Discord are highlighted in *Clan Settings → Members* (when the Rank column is shown), with the rank they should get. In the rank menu, the right rank is highlighted in green. When the rank is given, the plugin tells the bot so the application is closed in Discord.
- **Saved ranks:** the bot remembers every member's rank, so members who were kicked for inactivity and rejoin are shown with the rank they should get back.
- **Inactive members:** with the *Last seen* and *Expel* columns shown, members not seen for 30 days or more are highlighted in yellow (staff ranks excluded).
- **Side panel:** a searchable member list with Discord user, 07Modge entry, last seen, previous names and staff notes, and a list of rank-ups waiting.
- **Name changes:** previous names come from the clan's Wise Old Man group.
- **Chat log (optional):** sends the clan chat to a Discord channel chosen by the staff.
- **Discord linking:** members run `/link` in Discord and type a code in clan chat; the plugin of a staff member who is online confirms it.

## Setup (clan staff)

1. In the clan's Discord, run `/plugin-token hent` and copy the key (starts with `kb_`).
2. In RuneLite, open the settings for **07Norge**:
   - turn on **Connect to clan bot**
   - paste the key into **Token**
3. The side panel should say **Connected as &lt;your Discord name&gt;**.

The connection to the clan bot is off by default. When it is on, the plugin talks to the clan's own server (`discbot.vegarvedaa.no`), which is not controlled or verified by the RuneLite developers.

## Development

Requires JDK 11 or newer.

```bash
./gradlew run      # starts RuneLite in developer mode with the plugin loaded
./gradlew test     # unit tests
```
