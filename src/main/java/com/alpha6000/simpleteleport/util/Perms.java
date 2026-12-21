package com.alpha6000.simpleteleport.util;

import org.bukkit.command.CommandSender;

/** Permission checks shared by commands, menus and dialogs. */
public final class Perms {
    public static final String ADMIN = "simpleteleport.admin";
    public static final String BOOK_USE = "simpleteleport.book.use";

    private Perms() {
    }

    /** OPs and holders of simpleteleport.admin may set points, world teleports and events, and edit world rules. */
    public static boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission(ADMIN);
    }
}
