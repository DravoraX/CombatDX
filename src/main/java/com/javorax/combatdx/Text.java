package com.javorax.combatdx;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import java.util.Locale;

final class Text {
    private Text() {}
    static final String BRAND = "§c§lᴄᴏᴍʙᴀᴛ §f§lᴅx §8› §r";
    private static volatile boolean actionBar = true;
    private static final String GLYPHS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    static String small(String value) {
        var out = new StringBuilder();
        for (char ch : value.toLowerCase(Locale.ROOT).replace('_', ' ').toCharArray())
            out.append(ch >= 'a' && ch <= 'z' ? GLYPHS.charAt(ch - 'a') : ch);
        return out.toString();
    }

    static String msg(String template, long seconds) {
        return ChatColor.translateAlternateColorCodes('&', template.replace("{time}", Long.toString(seconds)));
    }

    static void bar(Player p, String text) {
        if (text.isEmpty()) return;
        if (actionBar) {
            try {
                SpigotBar.send(p, text);
                return;
            } catch (LinkageError missingChatLibrary) {
                actionBar = false;
            } catch (UnsupportedOperationException unavailable) {
                // Some player implementations only support chat.
            }
        }
        p.sendMessage(text);
    }

    // Keep Bungee types out of Text's verifier on plain CraftBukkit.
    private static final class SpigotBar {
        static void send(Player p, String text) {
            p.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(text));
        }
    }

    static void feedback(Player p, Settings s, String text) {
        if (text.isEmpty()) return;
        if (s.display() == Settings.Display.CHAT) p.sendMessage(text);
        else bar(p, text);
    }
}
