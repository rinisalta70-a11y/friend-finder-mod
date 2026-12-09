package com.friendfinder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FriendFinderClient implements ClientModInitializer {
    public static final String MOD_ID = "friendfinder";
    public static final Logger LOGGER = LoggerFactory.getLogger("Friend Finder");

    public static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        FriendStore.load();

        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.friendfinder.open",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                KeyBinding.Category.create(Identifier.of(MOD_ID, "main"))));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.wasPressed()) {
                if (client.currentScreen == null && client.player != null) {
                    client.setScreen(new FriendFinderScreen());
                }
            }
            Messenger.tick(client);
        });

        // Hide Friend Finder's private messages from chat and handle them
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
                !Messenger.onMessage(message.getString(), sender));
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) ->
                overlay || !Messenger.onMessage(message.getString(), null));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> Messenger.onJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Messenger.onLeave());

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.of(MOD_ID, "compass"),
                (context, tickCounter) -> CompassHud.render(context));

        LOGGER.info("Friend Finder loaded");
    }

    public static String keyName() {
        return openKey == null ? "O" : openKey.getBoundKeyLocalizedText().getString();
    }

    public static void notify(String msg) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal("[Friend Finder] ").formatted(Formatting.AQUA)
                .append(Text.literal(msg).formatted(Formatting.WHITE)), false);
    }
}
