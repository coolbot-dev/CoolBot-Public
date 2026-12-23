package dev.coolbot.bot.listeners;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.jetbrains.annotations.NotNull;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildMessageUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildActivity;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

public class ActivityListener extends ListenerAdapter {

    private final LifecycleService lifecycleService = new LifecycleService();

    @Override
    public void onMessageReceived(@NotNull MessageReceivedEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (!event.isFromGuild()) {
            return;
        }
        if(event.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())){
            return;
        }
        String guildID = event.getGuild().getId();
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildID);
        if(guildConfig == null){
            return;
        }
        GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        if(!activityMonitor.isEnabled()){
            return;
        }
        String userID = event.getAuthor().getId();
        Optional<GuildActivity> guildActvityByID = DBUtils.findGuildActvityByID(guildID + ":" + userID);
        if(guildActvityByID.isEmpty()){
            GuildActivity guildActivity = (GuildActivity) new GuildActivity(guildID + ":" + userID)
                    .recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName())
                    .updateSelf();
            Log.info("Activity Monitor: created activity profile from message | " + Log.context(event.getGuild(), event.getAuthor().getId())
                    + " active=" + guildActivity.isActive()
                    + " recorded=" + guildActivity.hasRecordedActivity()
                    + " event=" + guildActivity.getLastEvent());
            if (event.getMember() != null) {
                lifecycleService.handleActivityRecorded(event.getGuild(), event.getMember(), guildActivity);
            }
            checkAndReactivate(guildActivity, event.getGuild());
            return;
        }
        GuildActivity guildActivity = guildActvityByID.get();
        guildActivity.recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName()).updateSelf();
        if (event.getMember() != null) {
            lifecycleService.handleActivityRecorded(event.getGuild(), event.getMember(), guildActivity);
        }
        checkAndReactivate(guildActivity, event.getGuild());
    }



    @Override
    public void onMessageReactionAdd(@NotNull MessageReactionAddEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (!event.isFromGuild()) {
            return;
        }
        if(event.getUser().getId().equals(Bot.jda.getSelfUser().getId())){
            return;
        }
        String guildID = event.getGuild().getId();
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildID);
        if(guildConfig == null){
            return;
        }
        GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        if(!activityMonitor.isEnabled()){
            return;
        }
        String userID = event.getUser().getId();
        Optional<GuildActivity> guildActvityByID = DBUtils.findGuildActvityByID(guildID + ":" + userID);
        if(guildActvityByID.isEmpty()){
            GuildActivity guildActivity = (GuildActivity) new GuildActivity(guildID + ":" + userID)
                    .recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName())
                    .updateSelf();
            Log.info("Activity Monitor: created activity profile from reaction | " + Log.context(event.getGuild(), userID)
                    + " active=" + guildActivity.isActive()
                    + " recorded=" + guildActivity.hasRecordedActivity()
                    + " event=" + guildActivity.getLastEvent());
            Member member = event.getMember() != null ? event.getMember() : event.getGuild().getMemberById(userID);
            if (member != null) {
                lifecycleService.handleActivityRecorded(event.getGuild(), member, guildActivity);
            }
            checkAndReactivate(guildActivity, event.getGuild());
            return;
        }
        GuildActivity guildActivity = guildActvityByID.get();
        guildActivity.recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName()).updateSelf();
        Member member = event.getMember() != null ? event.getMember() : event.getGuild().getMemberById(userID);
        if (member != null) {
            lifecycleService.handleActivityRecorded(event.getGuild(), member, guildActivity);
        }
        event.retrieveMessage().queue(message -> GuildMessageUtils.upsertFromDiscordMessage(message, message.getMember()), ignored -> {});
        checkAndReactivate(guildActivity, event.getGuild());
    }

    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if(event.getMember().getUser().isBot()){
            return;
        }

        String guildID = event.getGuild().getId();
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildID);
        if(guildConfig == null){
            return;
        }
        GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        if(!activityMonitor.isEnabled()){
            return;
        }
        String userID = event.getMember().getId();
        Optional<GuildActivity> guildActvityByID = DBUtils.findGuildActvityByID(guildID + ":" + userID);
        if(guildActvityByID.isEmpty()){
            GuildActivity guildActivity = (GuildActivity) new GuildActivity(guildID + ":" + userID)
                    .recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName())
                    .updateSelf();
            Log.info("Activity Monitor: created activity profile from voice | " + Log.context(event.getGuild(), userID)
                    + " active=" + guildActivity.isActive()
                    + " recorded=" + guildActivity.hasRecordedActivity()
                    + " event=" + guildActivity.getLastEvent());
            lifecycleService.handleActivityRecorded(event.getGuild(), event.getMember(), guildActivity);
            checkAndReactivate(guildActivity, event.getGuild());
            return;
        }
        GuildActivity guildActivity = guildActvityByID.get();
        guildActivity.recordActivity(ZonedDateTime.now(), event.getClass().getSimpleName()).updateSelf();
        Log.info("Activity Monitor: voice activity recorded | " + Log.context(event.getGuild(), userID)
                + " active=" + guildActivity.isActive()
                + " recorded=" + guildActivity.hasRecordedActivity()
                + " event=" + guildActivity.getLastEvent());
        lifecycleService.handleActivityRecorded(event.getGuild(), event.getMember(), guildActivity);
        checkAndReactivate(guildActivity, event.getGuild());

    }


    public void checkAndReactivate(GuildActivity activity, Guild guild) {
        lifecycleService.maybeReactivateFromActivityMonitor(guild, activity);
    }

}
