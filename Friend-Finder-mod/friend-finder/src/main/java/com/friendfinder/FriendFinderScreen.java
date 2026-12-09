package com.friendfinder;

import com.friendfinder.FriendStore.Friend;
import com.friendfinder.FriendStore.Status;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Uuids;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The Friend Finder panel (opens with O). */
public class FriendFinderScreen extends Screen {
    // colours
    private static final int BG = 0xF0121620;
    private static final int HEADER_TOP = 0xFF1E2738;
    private static final int HEADER_BOTTOM = 0xFF151B27;
    private static final int BORDER = 0xFF2B3648;
    private static final int ACCENT = 0xFF3BD18A;
    private static final int TEXT = 0xFFE8EDF3;
    private static final int MUTED = 0xFF8A96A8;
    private static final int YELLOW = 0xFFF5C542;
    private static final int RED = 0xFFEF5B5B;

    private static final int PW = 340;
    private static final int PH = 220;
    private static final int ROW = 22;

    private int px, py;
    private int listX, listY, listW, listH;
    private int rightX, rightW;

    private TextFieldWidget addField;
    private String fieldText = "";
    private String selected = null;
    private int scroll = 0;
    private int seenRevision = -1;
    private String feedback = null;
    private long feedbackUntil = 0L;

    public FriendFinderScreen() {
        super(Text.literal("Friend Finder"));
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        px = (this.width - PW) / 2;
        py = Math.max(4, (this.height - PH) / 2);
        listX = px + 8;
        listW = 132;
        listY = py + 70;
        listH = PH - 70 - 34;
        rightX = px + 150;
        rightW = PW - 150 - 10;
        seenRevision = FriendStore.revision;

        addField = new TextFieldWidget(this.textRenderer, listX + 1, py + 46, listW - 28, 16, Text.literal("Player name"));
        addField.setMaxLength(16);
        addField.setText(fieldText);
        addField.setPlaceholder(Text.literal("Player name").formatted(Formatting.DARK_GRAY));
        addField.setChangedListener(s -> fieldText = s);
        addDrawableChild(addField);
        addDrawableChild(ButtonWidget.builder(Text.literal("+").formatted(Formatting.GREEN), b -> addFriend())
                .dimensions(listX + listW - 24, py + 45, 24, 18).build());

        Friend f = selectedFriend();
        if (f != null) {
            int by = py + 88;
            switch (f.status) {
                case FRIEND -> {
                    addDrawableChild(ButtonWidget.builder(shareLabel(f), b -> {
                        Messenger.toggleShare(f);
                        b.setMessage(shareLabel(f));
                    }).dimensions(rightX, by, rightW, 20).build());
                    addDrawableChild(ButtonWidget.builder(Text.literal("Remove friend").formatted(Formatting.RED), b -> {
                        Messenger.removeOrDecline(f);
                        selected = null;
                        clearAndInit();
                    }).dimensions(rightX, py + PH - 56, rightW, 18).build());
                }
                case INCOMING -> {
                    int half = (rightW - 4) / 2;
                    addDrawableChild(ButtonWidget.builder(Text.literal("Accept").formatted(Formatting.GREEN), b -> {
                        Messenger.accept(f);
                        flash("You and " + f.name + " are now friends!");
                        clearAndInit();
                    }).dimensions(rightX, by, half, 20).build());
                    addDrawableChild(ButtonWidget.builder(Text.literal("Decline").formatted(Formatting.RED), b -> {
                        Messenger.removeOrDecline(f);
                        selected = null;
                        clearAndInit();
                    }).dimensions(rightX + half + 4, by, half, 20).build());
                }
                case OUTGOING -> addDrawableChild(ButtonWidget.builder(Text.literal("Cancel request"), b -> {
                    Messenger.removeOrDecline(f);
                    selected = null;
                    clearAndInit();
                }).dimensions(rightX, by, rightW, 20).build());
            }
        }

        // bottom settings bar
        FriendStore.Settings s = FriendStore.settings();
        int bw = (PW - 16 - 8) / 3;
        int bottomY = py + PH - 26;
        addDrawableChild(ButtonWidget.builder(compassLabel(), b -> {
            s.hudEnabled = !s.hudEnabled;
            FriendStore.save();
            b.setMessage(compassLabel());
        }).dimensions(px + 8, bottomY, bw, 18).build());
        addDrawableChild(ButtonWidget.builder(cornerLabel(), b -> {
            s.hudCorner = (s.hudCorner + 1) % CompassHud.CORNER_NAMES.length;
            FriendStore.save();
            b.setMessage(cornerLabel());
        }).dimensions(px + 8 + bw + 4, bottomY, bw, 18).build());
        addDrawableChild(ButtonWidget.builder(speedLabel(), b -> {
            s.speed = (s.speed + 1) % Messenger.SPEED_NAMES.length;
            FriendStore.save();
            b.setMessage(speedLabel());
        }).dimensions(px + 8 + (bw + 4) * 2, bottomY, bw, 18).build());

        seenRevision = FriendStore.revision;
    }

    private static Text shareLabel(Friend f) {
        return Text.literal("Share my location: ")
                .append(f.shareWith ? Text.literal("ON").formatted(Formatting.GREEN) : Text.literal("OFF").formatted(Formatting.RED));
    }

    private static Text compassLabel() {
        return Text.literal("Compass: " + (FriendStore.settings().hudEnabled ? "On" : "Off"));
    }

    private static Text cornerLabel() {
        int c = Math.floorMod(FriendStore.settings().hudCorner, CompassHud.CORNER_NAMES.length);
        return Text.literal(CompassHud.CORNER_NAMES[c]);
    }

    private static Text speedLabel() {
        return Text.literal("Updates: " + Messenger.speedName());
    }

    // ------------------------------------------------------------------ logic

    private void addFriend() {
        String name = addField.getText().trim();
        if (name.isEmpty()) return;
        String msg = Messenger.addFriend(name);
        Friend f = FriendStore.get(name);
        if (f != null) selected = f.name;
        fieldText = "";
        flash(msg);
        clearAndInit();
    }

    private void flash(String msg) {
        feedback = msg;
        feedbackUntil = System.currentTimeMillis() + 4000;
    }

    private Friend selectedFriend() {
        return FriendStore.get(selected);
    }

    private List<Friend> entries() {
        List<Friend> out = new ArrayList<>();
        for (Friend f : FriendStore.all()) if (f.status == Status.INCOMING) out.add(f);
        for (Friend f : FriendStore.all()) if (f.status == Status.FRIEND && f.online) out.add(f);
        for (Friend f : FriendStore.all()) if (f.status == Status.FRIEND && !f.online) out.add(f);
        for (Friend f : FriendStore.all()) if (f.status == Status.OUTGOING) out.add(f);
        return out;
    }

    @Override
    public void tick() {
        super.tick();
        if (FriendStore.revision != seenRevision) {
            boolean hadFocus = addField != null && addField.isFocused();
            clearAndInit();
            if (hadFocus) setFocused(addField);
        }
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean keyPressed(KeyInput input) {
        int keyCode = input.key();
        if (addField != null && addField.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            addFriend();
            return true;
        }
        if ((addField == null || !addField.isFocused()) && FriendFinderClient.openKey.matchesKey(input)) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        double mouseX = click.x(), mouseY = click.y();
        if (click.button() == 0 && mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            int idx = (int) ((mouseY - listY + scroll) / ROW);
            List<Friend> list = entries();
            if (idx >= 0 && idx < list.size()) {
                selected = list.get(idx).name;
                MinecraftClient.getInstance().getSoundManager()
                        .play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                clearAndInit();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            int max = Math.max(0, entries().size() * ROW - listH);
            scroll = Math.max(0, Math.min(max, scroll - (int) (verticalAmount * ROW)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        // drop shadow + panel
        ctx.fill(px + 3, py + 3, px + PW + 3, py + PH + 3, 0x60000000);
        ctx.fill(px, py, px + PW, py + PH, BG);
        ctx.fillGradient(px, py, px + PW, py + 32, HEADER_TOP, HEADER_BOTTOM);
        ctx.fill(px, py + 32, px + PW, py + 33, ACCENT);
        ctx.drawBorder(px - 1, py - 1, PW + 2, PH + 2, BORDER);
        // left column
        ctx.fill(px + 6, py + 38, px + 6 + listW + 4, py + PH - 32, 0x30000000);
        // divider above settings
        ctx.fill(px + 6, py + PH - 31, px + PW - 6, py + PH - 30, BORDER);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);

        // header
        drawMiniCompass(ctx, px + 16, py + 16);
        ctx.drawText(this.textRenderer, "Friend Finder", px + 30, py + 7, TEXT, true);
        ctx.drawText(this.textRenderer, "find your friends anywhere", px + 30, py + 19, MUTED, false);
        if (feedback != null && System.currentTimeMillis() < feedbackUntil) {
            String fb = this.textRenderer.trimToWidth(feedback, 170);
            int w = this.textRenderer.getWidth(fb);
            ctx.drawText(this.textRenderer, fb, px + PW - 10 - w, py + 13, ACCENT, false);
        }

        ctx.drawText(this.textRenderer, "ADD FRIEND", listX + 1, py + 37, MUTED, false);
        ctx.fill(listX, py + 66, listX + listW, py + 67, BORDER);

        drawList(ctx, mouseX, mouseY);
        drawDetails(ctx);
    }

    private void drawList(DrawContext ctx, int mouseX, int mouseY) {
        List<Friend> list = entries();
        int max = Math.max(0, list.size() * ROW - listH);
        if (scroll > max) scroll = max;

        if (list.isEmpty()) {
            ctx.drawTextWrapped(this.textRenderer, Text.literal("No friends yet. Type a name above and press +"),
                    listX + 4, listY + 6, listW - 8, MUTED);
            return;
        }

        ctx.enableScissor(listX, listY, listX + listW, listY + listH);
        for (int i = 0; i < list.size(); i++) {
            Friend f = list.get(i);
            int y = listY + i * ROW - scroll;
            if (y + ROW < listY || y > listY + listH) continue;

            boolean sel = f.name.equals(selected);
            boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + ROW
                    && mouseY >= listY && mouseY < listY + listH;
            if (sel) {
                ctx.fill(listX, y, listX + listW, y + ROW, 0x403BD18A);
                ctx.fill(listX, y, listX + 2, y + ROW, ACCENT);
            } else if (hover) {
                ctx.fill(listX, y, listX + listW, y + ROW, 0x18FFFFFF);
            }

            drawHead(ctx, f, listX + 5, y + 3, 16);
            if (f.status == Status.FRIEND) {
                ctx.fill(listX + 17, y + 15, listX + 22, y + 20, 0xFF121620);
                ctx.fill(listX + 18, y + 16, listX + 21, y + 19, f.online ? ACCENT : 0xFF5A6578);
            }

            String name = this.textRenderer.trimToWidth(f.name, listW - 58);
            ctx.drawText(this.textRenderer, name, listX + 26, y + 3, TEXT, false);

            String sub;
            int subColor = MUTED;
            switch (f.status) {
                case INCOMING -> {
                    sub = "wants to be friends";
                    subColor = YELLOW;
                }
                case OUTGOING -> sub = "request sent";
                default -> sub = f.online ? "online" : "offline";
            }
            ctx.drawText(this.textRenderer, this.textRenderer.trimToWidth(sub, listW - 30), listX + 26, y + 12, subColor, false);

            if (f.mutualSharing()) {
                ctx.drawText(this.textRenderer, "LIVE", listX + listW - 4 - this.textRenderer.getWidth("LIVE"), y + 3, ACCENT, false);
            } else if (f.status == Status.INCOMING) {
                ctx.drawText(this.textRenderer, "!", listX + listW - 8, y + 3, YELLOW, false);
            }
        }
        ctx.disableScissor();

        if (max > 0) {
            int barH = Math.max(10, listH * listH / (list.size() * ROW));
            int barY = listY + (listH - barH) * scroll / max;
            ctx.fill(listX + listW + 1, barY, listX + listW + 3, barY + barH, 0x80FFFFFF);
        }
    }

    private void drawDetails(DrawContext ctx) {
        Friend f = selectedFriend();
        if (f == null) {
            int cx = rightX + rightW / 2;
            drawBigCompass(ctx, cx, py + 72);
            ctx.drawCenteredTextWithShadow(this.textRenderer, "Pick a friend on the left", cx, py + 104, TEXT);
            ctx.drawTextWrapped(this.textRenderer,
                    Text.literal("Add a friend by name. When they add you back, click them and turn on location sharing. Once you BOTH turn it on, a compass shows where they are.")
                            .formatted(Formatting.GRAY),
                    rightX + 4, py + 120, rightW - 8, MUTED);
            return;
        }

        drawHead(ctx, f, rightX, py + 42, 32);
        ctx.drawText(this.textRenderer, f.name, rightX + 40, py + 45, TEXT, true);

        String status;
        int statusColor;
        switch (f.status) {
            case INCOMING -> {
                status = "Wants to be your friend";
                statusColor = YELLOW;
            }
            case OUTGOING -> {
                status = "Waiting for them to add you back";
                statusColor = MUTED;
            }
            default -> {
                status = f.online ? "Online - Friend" : "Offline - Friend";
                statusColor = f.online ? ACCENT : MUTED;
            }
        }
        ctx.drawText(this.textRenderer, this.textRenderer.trimToWidth(status, rightW - 42), rightX + 40, py + 58, statusColor, false);

        int y = py + 116;
        switch (f.status) {
            case INCOMING -> ctx.drawTextWrapped(this.textRenderer,
                    Text.literal("Accept to become friends. Then you can both choose to share locations."),
                    rightX, y, rightW, MUTED);
            case OUTGOING -> ctx.drawTextWrapped(this.textRenderer,
                    Text.literal(f.name + " needs Friend Finder too, and has to add you back (or accept your request). Requests are sent while you're both on the same server."),
                    rightX, y, rightW, MUTED);
            case FRIEND -> drawSharingInfo(ctx, f, y);
        }
    }

    private void drawSharingInfo(DrawContext ctx, Friend f, int y) {
        ctx.drawText(this.textRenderer, "You share:", rightX, y, MUTED, false);
        drawOnOff(ctx, f.shareWith, rightX + 90, y);

        ctx.drawText(this.textRenderer, this.textRenderer.trimToWidth(f.name, 70) + " shares:", rightX, y + 11, MUTED, false);
        if (f.theyShare == null) {
            ctx.drawText(this.textRenderer, "?", rightX + 90, y + 11, MUTED, false);
        } else {
            drawOnOff(ctx, f.theyShare, rightX + 90, y + 11);
        }

        String line;
        int color = MUTED;
        if (!f.online) {
            line = f.name + " is offline (or on another server).";
        } else if (!f.shareWith) {
            line = "Turn sharing on. Once you both do, you'll see each other on the compass.";
        } else if (!Boolean.TRUE.equals(f.theyShare)) {
            line = "Waiting for " + f.name + " to turn sharing on too.";
        } else if (!f.hasPos && !isLoaded(f)) {
            line = "Both on! Waiting for their location...";
            color = ACCENT;
        } else {
            line = liveLine(f);
            color = ACCENT;
        }
        ctx.drawTextWrapped(this.textRenderer, Text.literal(line), rightX, y + 26, rightW, color);
    }

    private boolean isLoaded(Friend f) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return false;
        return mc.world.getPlayers().stream().anyMatch(p -> p.getGameProfile().name().equalsIgnoreCase(f.name));
    }

    private String liveLine(Friend f) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return "On your compass!";
        double x = f.x + 0.5, z = f.z + 0.5;
        String dim = f.dim;
        if (mc.world != null) {
            for (var p : mc.world.getPlayers()) {
                if (p.getGameProfile().name().equalsIgnoreCase(f.name)) {
                    x = p.getX();
                    z = p.getZ();
                    dim = Messenger.currentDim();
                    break;
                }
            }
        }
        if (!dim.equals(Messenger.currentDim())) return "On your compass! They're in " + CompassHud.dimName(dim) + ".";
        double dx = x - mc.player.getX(), dz = z - mc.player.getZ();
        return "On your compass! " + CompassHud.formatDistance(Math.sqrt(dx * dx + dz * dz)) + " away.";
    }

    private void drawOnOff(DrawContext ctx, boolean on, int x, int y) {
        ctx.drawText(this.textRenderer, on ? "ON" : "OFF", x, y, on ? ACCENT : RED, false);
    }

    private void drawHead(DrawContext ctx, Friend f, int x, int y, int size) {
        SkinTextures skin = null;
        ClientPlayNetworkHandler h = MinecraftClient.getInstance().getNetworkHandler();
        if (h != null) {
            PlayerListEntry e = h.getPlayerListEntry(f.name);
            if (e != null) skin = e.getSkinTextures();
        }
        if (skin == null) {
            UUID id = null;
            if (f.uuid != null) {
                try {
                    id = UUID.fromString(f.uuid);
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (id == null) id = Uuids.getOfflinePlayerUuid(f.name);
            skin = DefaultSkinHelper.getSkinTextures(id);
        }
        PlayerSkinDrawer.draw(ctx, skin, x, y, size);
    }

    private void drawMiniCompass(DrawContext ctx, int cx, int cy) {
        ctx.fill(cx - 6, cy - 6, cx + 6, cy + 6, 0xFF1B2230);
        ctx.drawBorder(cx - 7, cy - 7, 14, 14, ACCENT);
        ctx.fill(cx - 1, cy - 5, cx + 1, cy, ACCENT);
        ctx.fill(cx - 1, cy, cx + 1, cy + 5, MUTED);
    }

    private void drawBigCompass(DrawContext ctx, int cx, int cy) {
        ctx.fill(cx - 14, cy - 14, cx + 14, cy + 14, 0xFF1B2230);
        ctx.drawBorder(cx - 15, cy - 15, 30, 30, BORDER);
        for (int i = 0; i < 6; i++) {
            ctx.fill(cx - 1 - (5 - i) / 2, cy - 11 + i * 2, cx + 1 + (5 - i) / 2, cy - 9 + i * 2, ACCENT);
        }
        ctx.fill(cx - 1, cy + 1, cx + 1, cy + 11, MUTED);
    }
}
