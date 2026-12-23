package dev.coolbot.bot.db.dbutils;

import dev.coolbot.bot.db.objects.GuildBrandingProfile;

public class GuildBrandingProfileUtils {
    private static final String COLLECTION = "guild_branding_profiles";

    public static GuildBrandingProfile findByGuildId(String guildId) {
        return DBUtils.getObjInDB(COLLECTION, guildId, GuildBrandingProfile.class).orElse(null);
    }

    public static GuildBrandingProfile getOrCreate(String guildId) {
        GuildBrandingProfile profile = findByGuildId(guildId);
        if (profile == null) {
            profile = new GuildBrandingProfile(guildId);
            update(profile);
        }
        return profile;
    }

    public static void update(GuildBrandingProfile profile) {
        DBUtils.updateObjInDB(profile, true);
    }
}
