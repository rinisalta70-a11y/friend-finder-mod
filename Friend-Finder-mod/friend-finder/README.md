# Friend Finder (Fabric 1.21.11)

Add your friends, turn on location sharing, and a small compass shows each friend's name, an arrow pointing to them, and how far away they are.

## How it works in game
1. Press **O** to open the Friend Finder panel.
2. Type your friend's name and press **+**. They get a request in chat.
3. They open their panel (O) and either click **Accept** or add you back. Now you're friends.
4. Click their profile and turn on **Share my location**. They have to turn it on for you too.
5. When you've **both** turned it on, a small compass card shows their name, an arrow pointing to them, the distance, and ▲/▼ if they're above or below you.

Panel settings (bottom row):
- **Compass: On/Off** shows or hides the compass.
- **Corner** moves the compass between Top Left, Top Right, Middle Left and Middle Right.
- **Updates: Slow/Normal/Fast** sets how often your location is sent. Use Slow on strict servers.

You can change the O key in Options → Controls → Key Binds → Friend Finder.

## Works on any server, with limits
- Everyone involved needs Friend Finder installed. The server does **not** need it.
- The mod talks through hidden private messages (`/msg`). You won't see them in chat, so it works on any server that allows `/msg` while you're both online on that server.
- If a server blocks `/msg`, the mod can't send anything there. Networks that link several servers, like Hypixel, may also block it.
- **Privacy:** server staff can read private messages on some servers (for example with "social spy" plugins). Only share your location with people you trust, and only on servers where you're okay with that.
- When a friend is close enough for your game to load them, the arrow uses their exact position. Otherwise it uses their last update from a few seconds ago.
- If they're in a different dimension, the compass shows "in the Nether" (or wherever they are) instead of an arrow.

## Building the .jar
You need **Java 21** ([Adoptium Temurin 21](https://adoptium.net/)).

**Windows:** open a terminal in this folder and run:
```
gradlew build
```
**Mac/Linux:**
```
./gradlew build
```
The first build downloads Minecraft and the Fabric tools, which takes a few minutes. The mod ends up at `build/libs/friend-finder-1.0.0+mc1.21.11.jar`. Use that file, not the one ending in `-sources`.

**No Java?** Upload this folder to a GitHub repo. The included workflow builds the mod automatically. Download it from the repo's **Actions** tab → latest run → **friend-finder-jar**.

## Installing
1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21.11.
2. Put **Fabric API** (for 1.21.11) and the **friend-finder jar** in your `.minecraft/mods` folder.
3. Your friends do the same.

Your friends list is saved in `.minecraft/config/friendfinder.json`.
