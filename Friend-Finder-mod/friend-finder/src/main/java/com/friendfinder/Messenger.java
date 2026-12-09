package com.friendfinder;

import com.friendfinder.FriendStore.Friend;
import com.friendfinder.FriendStore.Status;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.util.Identifier;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Talks to other Friend Finder users through hidden private messages (/msg).
 * That way it works on any server that allows /msg, even if the server
 * doesn't have the mod. Messages that belong to the mod are hidden from chat.
 *
 * Format: [FF]1 TYPE fromName toName args...
 *   R          = friend request
 *   A          = accept request
 *   D          = decline / unfriend
 *   S on reply = my sharing switch (1/0), and whether I want your switch back (1/0)
 *   L x y z d  = my location
 */
public final class Messenger {
    private Messenger() {}

    public static final String MARKER = "[FF]";
    private static final String VERSION = "1";

    /** {time between my location updates, minimum gap between any two messages} in ms. */
    private static final long[][] SPEEDS = {{6000, 2500}, {3000, 1500}, {1500, 1100}};
    public static final String[] SPEED_NAMES = {"Slow", "Normal", "Fast"};

    private static final ArrayDeque<String> controlQueue = new ArrayDeque<>();
    private static final LinkedHashMap<String, String> locationQueue = new LinkedHashMap<>();
    private static final Map<String, long[]> lastLocSent = new HashMap<>(); // name -> {time, x, y, z, dimHash}
    private static final Map<String, Long> helloAt = new HashMap<>();
    private static Set<String> onlineNow = new HashSet<>();
    private static long lastSend = 0L;
    private static int tickCount = 0;

    // ---------------------------------------------------------------- lifecycle

    public static void onJoin() {
        reset();
    }

    public static void onLeave() {
        reset();
    }

    private static void reset() {
        controlQueue.clear();
        locationQueue.clear();
        lastLocSent.clear();
        helloAt.clear();
        onlineNow = new HashSet<>();
        for (Friend f : FriendStore.all()) {
            f.theyShare = null;
            f.hasPos = false;
            f.online = false;
        }
        FriendStore.touch();
    }

    // ---------------------------------------------------------------- helpers

    public static String myName() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) return mc.player.getGameProfile().name();
        return mc.getSession().getUsername();
    }

    public static boolean isOnline(String name) {
        return onlineNow.contains(name.toLowerCase(Locale.ROOT));
    }

    public static String speedName() {
        int s = Math.max(0, Math.min(2, FriendStore.settings().speed));
        return SPEED_NAMES[s];
    }

    private static long[] speed() {
        int s = Math.max(0, Math.min(2, FriendStore.settings().speed));
        return SPEEDS[s];
    }

    public static String currentDim() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return "";
        Identifier id = mc.world.getRegistryKey().getValue();
        return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
    }

    private static void sendControl(String to, String type, String... args) {
        if (controlQueue.size() > 40) return; // never flood the server
        StringBuilder sb = new StringBuilder();
        sb.append(MARKER).append(VERSION).append(' ').append(type).append(' ')
                .append(myName()).append(' ').append(to);
        for (String a : args) sb.append(' ').append(a);
        controlQueue.add("msg " + to + " " + sb);
    }

    // ---------------------------------------------------------------- actions from the panel

    /** Returns a short message to show the player. */
    public static String addFriend(String rawName) {
        String name = rawName.trim();
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return "That isn't a valid player name";
        if (name.equalsIgnoreCase(myName())) return "You can't add yourself :)";

        Friend f = FriendStore.get(name);
        if (f != null) {
            if (f.status == Status.INCOMING) {
                accept(f);
                return "You and " + f.name + " are now friends!";
            }
            if (f.status == Status.FRIEND) return f.name + " is already your friend";
            if (isOnline(f.name)) sendControl(f.name, "R");
            return "Request sent to " + f.name + " again";
        }

        String proper = properName(name);
        FriendStore.add(proper, Status.OUTGOING);
        if (isOnline(proper)) {
            sendControl(proper, "R");
            return "Friend request sent to " + proper;
        }
        return "Saved! Request goes out when " + proper + " is online";
    }

    public static void accept(Friend f) {
        f.status = Status.FRIEND;
        FriendStore.save();
        if (isOnline(f.name)) {
            sendControl(f.name, "A");
            sendControl(f.name, "S", f.shareWith ? "1" : "0", "1");
        }
    }

    public static void removeOrDecline(Friend f) {
        if (isOnline(f.name)) sendControl(f.name, "D");
        lastLocSent.remove(f.name.toLowerCase(Locale.ROOT));
        locationQueue.remove(f.name.toLowerCase(Locale.ROOT));
        FriendStore.remove(f);
    }

    public static void toggleShare(Friend f) {
        f.shareWith = !f.shareWith;
        if (!f.shareWith) {
            locationQueue.remove(f.name.toLowerCase(Locale.ROOT));
        }
        lastLocSent.remove(f.name.toLowerCase(Locale.ROOT)); // send a fresh location right away
        FriendStore.save();
        if (isOnline(f.name)) sendControl(f.name, "S", f.shareWith ? "1" : "0", "0");
    }

    private static String properName(String name) {
        ClientPlayNetworkHandler h = MinecraftClient.getInstance().getNetworkHandler();
        if (h != null) {
            for (PlayerListEntry e : h.getPlayerList()) {
                String n = e.getProfile().name();
                if (n != null && n.equalsIgnoreCase(name)) return n;
            }
        }
        return name;
    }

    // ---------------------------------------------------------------- tick

    public static void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        ClientPlayNetworkHandler h = mc.getNetworkHandler();
        if (h == null) return;
        long now = System.currentTimeMillis();

        if (++tickCount % 10 == 0) refreshOnline(h, now);

        // say hi to friends who just came online (after a short wait so they're fully in)
        Iterator<Map.Entry<String, Long>> it = helloAt.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> e = it.next();
            if (now < e.getValue()) continue;
            it.remove();
            Friend f = FriendStore.get(e.getKey());
            if (f == null || !isOnline(f.name)) continue;
            if (f.status == Status.FRIEND) sendControl(f.name, "S", f.shareWith ? "1" : "0", "1");
            else if (f.status == Status.OUTGOING) sendControl(f.name, "R");
        }

        // queue my location for friends where BOTH of us turned sharing on
        long[] sp = speed();
        int px = (int) Math.floor(mc.player.getX());
        int py = (int) Math.floor(mc.player.getY());
        int pz = (int) Math.floor(mc.player.getZ());
        String dim = currentDim();
        for (Friend f : FriendStore.all()) {
            if (!f.mutualSharing() || !isOnline(f.name)) continue;
            String key = f.name.toLowerCase(Locale.ROOT);
            long[] last = lastLocSent.get(key);
            boolean due;
            if (last == null) {
                due = true;
            } else {
                long age = now - last[0];
                double moved = Math.abs(px - last[1]) + Math.abs(py - last[2]) + Math.abs(pz - last[3]);
                boolean dimChanged = last[4] != dim.hashCode();
                due = (age >= sp[0] && (moved >= 2 || dimChanged)) || age >= 15000 || (dimChanged && age >= 1000);
            }
            if (due) {
                lastLocSent.put(key, new long[]{now, px, py, pz, dim.hashCode()});
                String payload = MARKER + VERSION + " L " + myName() + " " + f.name + " " + px + " " + py + " " + pz + " " + dim;
                locationQueue.put(key, "msg " + f.name + " " + payload);
            }
        }

        // send at most one message per gap so servers don't kick us for spam
        if (now - lastSend >= sp[1]) {
            String cmd = controlQueue.poll();
            if (cmd == null && !locationQueue.isEmpty()) {
                Iterator<Map.Entry<String, String>> li = locationQueue.entrySet().iterator();
                cmd = li.next().getValue();
                li.remove();
            }
            if (cmd != null) {
                h.sendChatCommand(cmd);
                lastSend = now;
            }
        }
    }

    private static void refreshOnline(ClientPlayNetworkHandler h, long now) {
        Set<String> names = new HashSet<>();
        Map<String, PlayerListEntry> entries = new HashMap<>();
        String me = myName().toLowerCase(Locale.ROOT);
        for (PlayerListEntry e : h.getPlayerList()) {
            String n = e.getProfile().name();
            if (n == null) continue;
            String low = n.toLowerCase(Locale.ROOT);
            if (low.equals(me)) continue;
            names.add(low);
            entries.put(low, e);
        }
        boolean changed = false;
        for (Friend f : FriendStore.all()) {
            String low = f.name.toLowerCase(Locale.ROOT);
            boolean on = names.contains(low);
            if (on && !onlineNow.contains(low)) {
                helloAt.put(low, now + 3000);
                PlayerListEntry e = entries.get(low);
                if (e != null && e.getProfile().id() != null) {
                    String id = e.getProfile().id().toString();
                    if (!id.equals(f.uuid)) {
                        f.uuid = id;
                        FriendStore.save();
                    }
                }
            }
            if (!on && f.online) {
                f.theyShare = null;
                f.hasPos = false;
                lastLocSent.remove(low);
                locationQueue.remove(low);
            }
            if (f.online != on) {
                f.online = on;
                changed = true;
            }
        }
        onlineNow = names;
        if (changed) FriendStore.touch();
    }

    // ---------------------------------------------------------------- receiving

    /**
     * Looks at a chat message. Returns true if it was a Friend Finder message
     * (so it gets hidden from chat).
     */
    public static boolean onMessage(String text, GameProfile sender) {
        if (text == null) return false;
        int i = text.indexOf(MARKER);
        if (i < 0) return false;
        String[] t = text.substring(i + MARKER.length()).trim().split("\\s+");
        if (t.length < 4 || !t[0].equals(VERSION)) return t.length > 0 && t[0].matches("\\d+");

        String type = t[1];
        String from = t[2];
        String to = t[3];
        String me = myName();

        if (from.equalsIgnoreCase(me)) return true;      // echo of my own message
        if (!to.equalsIgnoreCase(me)) return true;       // not meant for me
        if (sender != null && sender.name() != null && !sender.name().equalsIgnoreCase(from)) {
            return true;                                 // someone pretending to be someone else
        }
        if (!from.matches("[A-Za-z0-9_]{1,16}")) return true;

        try {
            handle(type, from, t);
        } catch (Exception e) {
            FriendFinderClient.LOGGER.debug("Bad Friend Finder message: {}", text, e);
        }
        return true;
    }

    private static void handle(String type, String from, String[] t) {
        Friend f = FriendStore.get(from);
        switch (type) {
            case "R" -> {
                if (f == null) {
                    FriendStore.add(from, Status.INCOMING);
                    FriendFinderClient.notify(from + " wants to be your friend! Press "
                            + FriendFinderClient.keyName() + " to accept.");
                } else if (f.status == Status.OUTGOING) {
                    // we both added each other
                    accept(f);
                    FriendFinderClient.notify("You and " + f.name + " are now friends!");
                } else if (f.status == Status.FRIEND) {
                    sendControl(f.name, "A");
                    sendControl(f.name, "S", f.shareWith ? "1" : "0", "0");
                }
            }
            case "A" -> {
                if (f != null && f.status == Status.OUTGOING) {
                    f.status = Status.FRIEND;
                    FriendStore.save();
                    sendControl(f.name, "S", f.shareWith ? "1" : "0", "1");
                    FriendFinderClient.notify(f.name + " accepted your friend request!");
                }
            }
            case "D" -> {
                if (f != null) {
                    String msg = f.status == Status.OUTGOING
                            ? f.name + " declined your friend request."
                            : f.name + " removed you as a friend.";
                    lastLocSent.remove(f.name.toLowerCase(Locale.ROOT));
                    locationQueue.remove(f.name.toLowerCase(Locale.ROOT));
                    FriendStore.remove(f);
                    FriendFinderClient.notify(msg);
                }
            }
            case "S" -> {
                if (f == null || f.status != Status.FRIEND || t.length < 5) return;
                boolean on = t[4].equals("1");
                boolean wantsReply = t.length >= 6 && t[5].equals("1");
                Boolean before = f.theyShare;
                f.theyShare = on;
                if (!on) f.hasPos = false;
                lastLocSent.remove(f.name.toLowerCase(Locale.ROOT)); // send them a fresh location
                FriendStore.touch();
                if (wantsReply) sendControl(f.name, "S", f.shareWith ? "1" : "0", "0");
                if (on && !Boolean.TRUE.equals(before)) {
                    if (f.shareWith) {
                        FriendFinderClient.notify(f.name + " is sharing location with you. Follow the arrow!");
                    } else {
                        FriendFinderClient.notify(f.name + " wants to share locations. Open the panel ("
                                + FriendFinderClient.keyName() + ") and turn sharing on.");
                    }
                } else if (!on && Boolean.TRUE.equals(before) && f.shareWith) {
                    FriendFinderClient.notify(f.name + " stopped sharing location.");
                }
            }
            case "L" -> {
                if (f == null || !f.shareWith || f.status != Status.FRIEND || t.length < 8) return;
                f.x = Integer.parseInt(t[4]);
                f.y = Integer.parseInt(t[5]);
                f.z = Integer.parseInt(t[6]);
                f.dim = t[7];
                f.hasPos = true;
                f.lastUpdate = System.currentTimeMillis();
                if (!Boolean.TRUE.equals(f.theyShare)) {
                    f.theyShare = true; // getting their location means they turned it on
                    FriendStore.touch();
                }
            }
            default -> { }
        }
    }
}
