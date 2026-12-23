package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterChangelogUtils;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.interactions.modals.ModalInteraction;

import java.util.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class RosterEditModal implements IModalInteraction {
    @Override
    public void handle(ModalInteractionContext ctx) {
        ModalInteraction modalInteraction = ctx.getModalInteraction();
        Guild guild = ctx.getGuild();
        Roster roster = DBUtils.findRosterByID(ctx.getArg(2)).get();
        if (ctx.getValue("roster_name").isPresent()) {
            String channelID = ctx.getArg(1);
            Optional<MessageChannel> optMessageChannel = MessageUtil.tryGetChannel(guild, channelID);
            if(optMessageChannel.isEmpty()){
                ctx.respond("Could not find channel!");
                return;
            }
            String name = ctx.getValue("roster_name").get();
            String description = ctx.getValue("roster_description").get();
            String rondevous = ctx.getValue("roster_rondevous").get();
            String startTime = ctx.getValue("roster_starttime").get();

            // Store original values for changelog
            String originalName = roster.getName();
            String originalDescription = roster.getDescription();
            String originalLocation = roster.getRondevous();
            long originalStartTime = roster.getStartTime();
            
            long newStartTime = 0;
            try{
                newStartTime = Long.parseLong(startTime);
            } catch (NumberFormatException e){
                ctx.respond("Your start time was not a valid long value");
                return;
            }

            // Track changes for changelog with old and new values
            List<dev.coolbot.bot.db.objects.RosterChangelog.FieldChange> changes = new ArrayList<>();
            if (!Objects.equals(originalName, name)) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "name",
                    originalName,
                    name
                ));
            }
            if (!Objects.equals(originalDescription, description)) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "description",
                    originalDescription,
                    description
                ));
            }
            if (!Objects.equals(originalLocation, rondevous)) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "location",
                    originalLocation,
                    rondevous
                ));
            }
            if (originalStartTime != newStartTime) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "startTime",
                    String.valueOf(originalStartTime),
                    String.valueOf(newStartTime)
                ));
            }

            roster.setName(name);
            roster.setDescription(description);
            roster.setRondevous(rondevous);
            roster.setStartTime(newStartTime);

            roster.updateSelf();
            
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "updated", ctx.getAuthorId(), roster);
            
            // Record changelog
            if (!changes.isEmpty()) {
                RosterChangelogUtils.recordChange(roster.getSnowflakeID(), ctx.getAuthorId(), changes);
            }


            Optional<Message> message = MessageUtil.tryGetMessage(ctx.getGuild(), roster.getMessageID(), roster.getChannelID());
            if(message.isEmpty()){
                ctx.respond("Cannot find the roster message");
                return;
            }
            message.get().editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue();
            ctx.respond("Roster updated!");
        } else {
            ctx.respondEmbed(EmbedUtils.error(new Exception("Invalid creation message")));
        }

    }

    @Override
    public String getName() {
        return "modal_roster_edit";
    }


}
