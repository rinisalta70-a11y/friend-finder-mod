package com.friendfinder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Saves your friends list and settings to config/friendfinder.json. */
public final class FriendStore {
    private FriendStore() {}

    public enum Status { FRIEND, OUTGOING, INCOMING }

    public static final class Friend {
        public String name;
        public String uuid;
        public Status status = Status.OUTGOING;
        /** Did I turn on location sharing with this friend? */
        public boolean shareWith = false;

        // Live data, not saved to disk
        /** Did they turn on sharing with me? null = unknown (offline / no reply yet). */
        public transient Boolean theyShare = null;
        public transient boolean hasPos = false;
        public transient int x, y, z;
        public transient String dim = "";
        public transient long lastUpdate = 0L;
        public transient boolean online = false;

        public boolean mutualSharing() {
            return status == Status.FRIEND && shareWith && Boolean.TRUE.equals(theyShare);
        }
    }

    public static final class Settings {
        public boolean hudEnabled = true;
        /** 0 top-left, 1 top-right, 2 middle-left, 3 middle-right */
        public int hudCorner = 0;
        /** 0 slow, 1 normal, 2 fast */
        public int speed = 1;
    }

    private static final class Data {
        List<Friend> friends = new ArrayList<>();
        Settings settings = new Settings();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Data data = new Data();
    /** Goes up every time something changes, so the panel knows to refresh. */
    public static int revision = 0;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("friendfinder.json");
    }

    public static void load() {
        Path f = file();
        if (Files.exists(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                Data d = GSON.fromJson(r, Data.class);
                if (d != null) data = d;
            } catch (Exception e) {
                FriendFinderClient.LOGGER.warn("Could not read friendfinder.json, starting fresh", e);
            }
        }
        if (data.friends == null) data.friends = new ArrayList<>();
        if (data.settings == null) data.settings = new Settings();
        data.friends.removeIf(fr -> fr == null || fr.name == null || fr.status == null);
        for (Friend fr : data.friends) {
            if (fr.dim == null) fr.dim = "";
        }
    }

    public static void save() {
        revision++;
        try {
            Files.createDirectories(file().getParent());
            try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
                GSON.toJson(data, w);
            }
        } catch (Exception e) {
            FriendFinderClient.LOGGER.warn("Could not save friendfinder.json", e);
        }
    }

    /** Marks a live (not saved) change so the panel redraws its buttons. */
    public static void touch() {
        revision++;
    }

    public static List<Friend> all() {
        return data.friends;
    }

    public static Settings settings() {
        return data.settings;
    }

    public static Friend get(String name) {
        if (name == null) return null;
        for (Friend f : data.friends) {
            if (f.name.equalsIgnoreCase(name)) return f;
        }
        return null;
    }

    public static Friend add(String name, Status status) {
        Friend f = new Friend();
        f.name = name;
        f.status = status;
        data.friends.add(f);
        save();
        return f;
    }

    public static void remove(Friend f) {
        data.friends.remove(f);
        save();
    }
}
