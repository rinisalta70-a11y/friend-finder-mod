package com.friendfinder;

import com.friendfinder.FriendStore.Friend;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/** The small compass cards that show each friend's name and an arrow pointing at them. */
public final class CompassHud {
    private CompassHud() {}

    public static final String[] CORNER_NAMES = {"Top Left", "Top Right", "Middle Left", "Middle Right"};

    private static final int CARD_W = 112;
    private static final int CARD_H = 24;
    private static final int GAP = 3;
    private static final int MAX_CARDS = 5;
    private static final long FORGET_AFTER_MS = 90_000;
    private static final long STALE_AFTER_MS = 20_000;

    /** An 11x11 arrow pointing up. */
    private static final String[] ARROW = {
            ".....#.....",
            "....###....",
            "...#####...",
            "..#######..",
            ".#########.",
            "###########",
            "....###....",
            "....###....",
            "....###....",
            "....###....",
            "....###....",
    };

    private record Target(String name, double x, double y, double z, String dim, boolean stale) {}

    public static int colorFor(String name) {
        float hue = Math.floorMod(name.toLowerCase().hashCode(), 360) / 360f;
        return 0xFF000000 | MathHelper.hsvToRgb(hue, 0.55f, 1.0f);
    }

    public static String dimName(String dim) {
        return switch (dim) {
            case "overworld" -> "the Overworld";
            case "the_nether" -> "the Nether";
            case "the_end" -> "the End";
            default -> dim;
        };
    }

    public static String formatDistance(double d) {
        if (d < 1000) return (int) Math.round(d) + "m";
        return String.format("%.1fkm", d / 1000.0);
    }

    private static List<Target> targets(MinecraftClient mc) {
        List<Target> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        String here = Messenger.currentDim();
        for (Friend f : FriendStore.all()) {
            if (!f.mutualSharing()) continue;
            // If they're close enough to be loaded, use their exact live position
            AbstractClientPlayerEntity live = null;
            for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
                if (p.getGameProfile().name().equalsIgnoreCase(f.name)) {
                    live = p;
                    break;
                }
            }
            if (live != null) {
                list.add(new Target(f.name, live.getX(), live.getY(), live.getZ(), here, false));
            } else if (f.hasPos && now - f.lastUpdate < FORGET_AFTER_MS) {
                list.add(new Target(f.name, f.x + 0.5, f.y, f.z + 0.5, f.dim, now - f.lastUpdate > STALE_AFTER_MS));
            }
            if (list.size() >= MAX_CARDS) break;
        }
        return list;
    }

    public static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        if (!FriendStore.settings().hudEnabled || mc.options.hudHidden) return;

        List<Target> list = targets(mc);
        if (list.isEmpty()) return;

        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();
        int total = list.size() * CARD_H + (list.size() - 1) * GAP;
        int corner = FriendStore.settings().hudCorner;
        int x, y;
        switch (corner) {
            case 1 -> {
                x = sw - CARD_W - 6;
                y = 6 + (mc.player.getStatusEffects().isEmpty() ? 0 : 52);
            }
            case 2 -> {
                x = 6;
                y = sh / 2 - total / 2;
            }
            case 3 -> {
                x = sw - CARD_W - 6;
                y = sh / 2 - total / 2;
            }
            default -> {
                x = 6;
                y = 6;
            }
        }

        for (Target t : list) {
            drawCard(ctx, mc, t, x, y);
            y += CARD_H + GAP;
        }
    }

    private static void drawCard(DrawContext ctx, MinecraftClient mc, Target t, int x, int y) {
        TextRenderer tr = mc.textRenderer;
        int color = colorFor(t.name);
        int textColor = t.stale ? 0xFFAAAAAA : 0xFFFFFFFF;

        // card
        ctx.fill(x, y, x + CARD_W, y + CARD_H, 0xB0101418);
        ctx.fill(x, y, x + 2, y + CARD_H, color);
        // compass circle box
        int bx = x + 4, by = y + 2;
        ctx.fill(bx, by, bx + 20, by + 20, 0xFF1B2230);
        ctx.drawBorder(bx, by, 20, 20, 0xFF2E3A4E);

        String here = Messenger.currentDim();
        double dx = t.x - mc.player.getX();
        double dy = t.y - mc.player.getY();
        double dz = t.z - mc.player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        String info;

        if (!t.dim.equals(here)) {
            ctx.drawCenteredTextWithShadow(tr, "?", bx + 10, by + 6, 0xFF888888);
            info = "in " + dimName(t.dim);
        } else if (dist < 3 && Math.abs(dy) < 4) {
            ctx.fill(bx + 8, by + 8, bx + 12, by + 12, color);
            info = "right here!";
        } else {
            float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
            float rel = MathHelper.wrapDegrees(targetYaw - mc.player.getYaw());
            drawArrow(ctx, bx + 10f, by + 10f, rel, t.stale ? 0xFF888888 : color);
            int h = (int) Math.round(dy);
            String height = Math.abs(h) >= 3 ? (h > 0 ? "  ▲" + h : "  ▼" + (-h)) : "";
            info = formatDistance(dist) + height;
        }
        if (t.stale) info += " (old)";

        String name = tr.trimToWidth(t.name, CARD_W - 32);
        ctx.drawText(tr, name, x + 28, y + 3, textColor, true);
        ctx.drawText(tr, tr.trimToWidth(info, CARD_W - 32), x + 28, y + 13, 0xFFB8C2D0, false);
    }

    private static void drawArrow(DrawContext ctx, float cx, float cy, float degrees, int color) {
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.rotate((float) Math.toRadians(degrees));
        m.translate(-5.5f, -5.5f);
        for (int row = 0; row < ARROW.length; row++) {
            String line = ARROW[row];
            int col = 0;
            while (col < line.length()) {
                if (line.charAt(col) != '#') {
                    col++;
                    continue;
                }
                int start = col;
                while (col < line.length() && line.charAt(col) == '#') col++;
                ctx.fill(start, row, col, row + 1, color);
            }
        }
        m.popMatrix();
    }
}
