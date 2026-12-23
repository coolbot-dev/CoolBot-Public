package dev.coolbot.bot.interactions.commands.trollcommands;

import dev.coolbot.bot.db.dbutils.UsersUtils;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class TrollPolicy {
    private static final Map<String, Long> cooldowns = new HashMap<>();

    static boolean allowed(boolean enabled, Member actor, Member target, Permission permission) {
        if (!enabled || actor == null || target == null || target.getUser().isBot()
                || !actor.hasPermission(permission) || !actor.canInteract(target)) return false;
        var user = UsersUtils.findUserByID(target.getId());
        if (user == null || user.isProtect()) return false;
        return reserve(actor.getId(), target.getId(), System.nanoTime());
    }

    static synchronized boolean reserve(String actor, String target, long now) {
        cooldowns.values().removeIf(end -> now - end >= 0);
        if (cooldowns.containsKey(actor) || cooldowns.containsKey(target)) return false;
        long end = now + TimeUnit.MINUTES.toNanos(5);
        cooldowns.put(actor, end);
        cooldowns.put(target, end);
        return true;
    }
}
