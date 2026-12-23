package dev.coolbot.bot.utils.spotify;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import se.michaelthelin.spotify.model_objects.specification.ArtistSimplified;
import se.michaelthelin.spotify.model_objects.specification.PlayHistory;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class SpotifyRunnable implements Runnable {
    private static final AtomicBoolean isRunning = new AtomicBoolean(false);

    @Override
    public void run() {
        // Prevent concurrent execution
        if (!isRunning.compareAndSet(false, true)) {
            return;
        }
        
        try {
            List<UserConfig> allUsers = UsersUtils.getAllUsers();
            Set<String> processedUserIds = new HashSet<>();
            for(UserConfig config : allUsers){
                String userId = config.getUserID();
                // Prevent processing the same user multiple times in one run
                // This can happen if the database has duplicate entries (data integrity issue)
                if (processedUserIds.contains(userId)) {
                    Log.debug("Duplicate user ID found in getAllUsers(): " + userId + " - skipping duplicate");
                    continue;
                }
                processedUserIds.add(userId);
                
                Optional<String> spotifyRefreshCode = config.getSpotifyRefreshCode();
                if(spotifyRefreshCode.isPresent()){
                    Log.info("Doing spotify for: " + userId);
                    Optional<String> code = SpotifyUtils.refreshAccessToken(spotifyRefreshCode.get());
                    if(code.isPresent()){
                        String access = code.get();
                        config.setSpotifyAccessCode(access);
                        config.updateSelf();
                        UserStorage storage = config.getStorage();
                        Set<CBTrack> tracks = storage.getTracks();
                        try{
                            List<PlayHistory> recentSongs = SpotifyUtils.getRecentSongs(access);
                            recentSongs.forEach(song -> {
                                if(tracks.stream().filter(track -> track.getTime().equals(ZonedDateTime.ofInstant(song.getPlayedAt().toInstant(), ZoneId.of("UTC")))).findFirst().isEmpty()){
                                    tracks.add(new CBTrack(song.getTrack(), ZonedDateTime.ofInstant(song.getPlayedAt().toInstant(), ZoneId.of("UTC"))));
                                }

                            });
                        } catch (Exception e){
                            Log.logStackTrace(e);
                        }
                        storage.setTracks(tracks);
                        publish(storage);
                    }
                }

            }
        } catch (Exception e){
            Log.error("Spotify error!");
            Log.logStackTrace(e);
        } finally {
            isRunning.set(false);
        }
    }

    private void publish(UserStorage storage){
        List<GuildConfig> spotifyGuilds = new ArrayList<>();
        Bot.jda.getGuilds().forEach(guild -> {
            GuildConfig config = GuildsUtils.findGuildByID(guild.getId());
            if(config.isSpotify()){
                spotifyGuilds.add(config);
            }
        });
        Set<CBTrack> tracks = storage.getTracks();
        List<CBTrack> sortedTracks = new ArrayList<>(tracks.stream().toList());
        Collections.sort(sortedTracks);
        for (CBTrack track : sortedTracks) {
            if(track.isPublished()){
                continue;
            }
            EmbedBuilder eb = new EmbedBuilder();
            CBTrack.SimpleTrack spTrack = track.getTrack();
            eb.setTitle(spTrack.getName(), "https://open.spotify.com/track/" + spTrack.getId());
            eb.setThumbnail(spTrack.getAlbumImageURL());
            StringBuilder artist = new StringBuilder();
            for (ArtistSimplified spTrackArtist : spTrack.getArtists()) {
                artist.append(spTrackArtist.getName()).append(", ");
            }
            eb.setDescription(String.format("<@%s> listened to **%s**\n" +
                    "> by **%s**\n" +
                    "> track %s on [%s](https://open.spotify.com/album/%s)\n", storage.getSnowflakeID(), spTrack.getName(), artist.substring(0, artist.length() - 2 ), spTrack.getTrackNumber(), spTrack.getAlbumName(), spTrack.getAlbumID()));
            eb.setTimestamp(track.getTime());
            eb.setFooter("Spotify v2");
            eb.setColor(new Random().nextInt());
            spotifyGuilds.forEach(guildConfig -> {
                Guild guild = Bot.jda.getGuildById(guildConfig.getGuildID());
                TextChannel channel = guild.getTextChannelById(guildConfig.getSpotifyChannelID());
                if(channel != null){
                    channel.sendMessageEmbeds(eb.build()).queue();
                }
            });
            tracks.remove(track);
            tracks.add(track.setPublished(true));

        }
        storage.setTracks(tracks).updateSelf();

    }
}
