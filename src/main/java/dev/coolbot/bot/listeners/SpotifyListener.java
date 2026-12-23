package dev.coolbot.bot.listeners;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.RichPresence;
import net.dv8tion.jda.api.events.user.update.UserUpdateActivitiesEvent;
import net.dv8tion.jda.api.events.user.update.UserUpdateOnlineStatusEvent;
import org.bson.Document;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class SpotifyListener extends CBGenericListener {

    public SpotifyListener() {
        super();
    }

    public static void publishToSpotifyChannels(EmbedBuilder eb, Member member) {
        List<GuildConfig> spotifyGuilds = new ArrayList<>();
        for (Document document : DBUtils.getAllObjectByColl("guilds")) {
            Gson gson = GsonUtils.getGson();
            GuildConfig guildConfig = gson.fromJson(document.toJson(), GuildConfig.class);
            if (guildConfig.isSpotify()) {
                spotifyGuilds.add(guildConfig);
            }
        }
        for (GuildConfig guildConfig : spotifyGuilds) {
            Guild guild;
            try {
                guild = Bot.jda.getGuildById(guildConfig.getGuildID());
                if (guild.getMemberById(member.getId()) != null) {
                    if (!guildConfig.getSpotifyChannelID().equals("CHANNEL_ID_HERE")) {
                        guild.getTextChannelById(guildConfig.getSpotifyChannelID()).sendMessageEmbeds(eb.build()).queue();
                    }
                }
            } catch (Exception e) {
                continue;
            }
        }

    }

    @Override
    public void onUserUpdateActivities(UserUpdateActivitiesEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Guild guild = event.getGuild();
        GuildConfig gc = GuildsUtils.findGuildByID(guild.getId());
        if (!gc.isSpotify()) {
            return;
        }
        RichPresence presence = null;
        Member member1 = event.getMember();
        List<Activity> activityList = member1.getActivities();
        for (Activity activity : activityList) {
            if (activity.getName().equals("Spotify")) {
                presence = activity.asRichPresence();
            }
        }
        if(UsersUtils.findUserByID(member1.getId()).getSpotifyRefreshCode().isPresent()){
            return;
        }


        if (presence != null) {

            String thumbName = (presence.getLargeImage().getText() + "-" + presence.getState());

            thumbName = thumbName.replaceAll("[^a-zA-Z0-9]", "");
            thumbName += ".jpg";


            if (!Files.exists(Path.of(Bot.config.getDirectory() + Bot.fileSep + "Assets" + Bot.fileSep + "Spotify" + Bot.fileSep + thumbName)) && Bot.config.isPublicOnInternet) {
                try {
                    InputStream in = new URL(presence.getLargeImage().getUrl()).openStream();
                    Files.copy(in, Paths.get(Bot.config.getDirectory() + Bot.fileSep + "Assets" + Bot.fileSep + "Spotify" + Bot.fileSep + thumbName));
                } catch (IOException e) {
                    logStackTrace(e);
                }
            }

            String lastSongString = UsersUtils.getSongStringFromUserByID(member1.getId());
            String songString = "`" + presence.getDetails() + "` on `" + presence.getLargeImage().getText() + "` by `" + presence.getState() + "`";


            if (lastSongString == null) {
                lastSongString = "";
            }
            long delta = UsersUtils.getSongDeltaByID(member1.getId());
            if (!lastSongString.equalsIgnoreCase(songString)) {

                boolean b = delta < 60000;
                if (delta > 10000) {
                    UsersUtils.addSongToUserByID(member1.getId(), songString);
                    EmbedBuilder eb = EmbedUtils.getBuilder();
                    eb.setTitle("Spotify", "https://open.spotify.com/search/" + presence.getDetails().replaceAll(" ", "%20"));
                    eb.setDescription("<@!" + member1.getId() + "> is now listening to **" + presence.getDetails() + "**\n> by **" + presence.getState() + "**\n> on **" + presence.getLargeImage().getText() + "**");
                    if (Bot.config.isPublicOnInternet) {
                        eb.setThumbnail(Bot.config.getCdnURL() + "/spotify/" + thumbName);
                    } else {
                        eb.setThumbnail(presence.getLargeImage().getUrl());
                    }

                    eb.setTimestamp(ZonedDateTime.now());
                    eb.setColor(new Random().nextInt() * Integer.MAX_VALUE);
                    if (b) {
                        eb.setFooter("(likely skipped previous song, only listened for " + delta / 1000 + " seconds)");
                    }
                    publishToSpotifyChannels(eb, member1);
                }

            }


        }

    }

    @Override
    public void onUserUpdateOnlineStatus(@NotNull UserUpdateOnlineStatusEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        UsersUtils.findUserByID(event.getUser().getId()).setLastSeen(ZonedDateTime.now()).updateSelf();
    }
}
