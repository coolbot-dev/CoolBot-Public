package dev.coolbot.bot.utils;

import net.dv8tion.jda.api.entities.Guild;

public final class Checks {
    /**
     * Checks if the given UID (User ID) can be parsed as a Long.
     * Returns true if the UID can be parsed as a Long, false otherwise.
     *
     * @param UID the user ID to be checked
     * @return true if the UID can be parsed as a Long, false otherwise
     */
    public static boolean UIDLong(String UID) {
        try {
            Long.parseLong(UID);
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    /**
     * Checks if the provided ID corresponds to a valid channel in the given guild.
     *
     * @param guild the guild to check
     * @param id    the ID of the channel
     * @return true if the ID corresponds to a valid channel, false otherwise
     */
    public static boolean isChannel(Guild guild, String id) {
        try {
            net.dv8tion.jda.internal.utils.Checks.isSnowflake(id);
        } catch (Exception e) {
            return false;
        }
        if (guild.getGuildChannelById(id) != null) {
            return true;
        }
        if (guild.getVoiceChannelById(id) != null) {
            return true;
        }
        if (guild.getTextChannelById(id) != null) {
            return true;
        }
        return guild.getCategoryById(id) != null;
    }
}
