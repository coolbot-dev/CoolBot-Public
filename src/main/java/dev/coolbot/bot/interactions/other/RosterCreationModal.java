package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.modals.ModalInteraction;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class RosterCreationModal implements IModalInteraction {
    @Override
    public void handle(ModalInteractionContext ctx) {
        ModalInteraction modalInteraction = ctx.getModalInteraction();
        Guild guild = ctx.getGuild();
        if (ctx.getValue("roster_name").isPresent()) {
            String channelID = ctx.getArg(1);
            Optional<MessageChannel> optMessageChannel = MessageUtil.tryGetChannel(guild, channelID);
            if(optMessageChannel.isEmpty()){
                ctx.respond("Could not find channel!");
                return;
            }
            String ownerID = ctx.getAuthorId();
            String name = ctx.getValue("roster_name").get();
            String description = ctx.getValue("roster_description").get();
            String rondevous = ctx.getValue("roster_rondevous").get();
            String roles = ctx.getValue("roster_roles").get();
            String startTime = ctx.getValue("roster_starttime").get();


            Roster roster = new Roster(ctx.getArg(2), channelID, ownerID, new APIMember(ctx.getMember()), name, description);
            roster.setRondevous(rondevous);
            try{
                long start = Long.parseLong(startTime);
                roster.setStartTime(start);
            } catch (NumberFormatException e){
                ctx.respond("Your start time was not a valid long value");
            }


            Map<String, Roster.RosterRole> rolesMap = new HashMap<>();
            for (String role : roles.split("\n")) {
                String[] split = role.split(":");
                if(split.length != 3){
                    ctx.respond("Invalid role format! Role: " + role);
                    return;
                }
                try{
                    int maxMembers = Integer.parseInt(split[1]);
                    String vcGroup = split[2];
                    String roleID = UUID.randomUUID().toString();
                    rolesMap.put(roleID, new Roster.RosterRole(roleID, split[0], maxMembers, vcGroup));
                } catch (NumberFormatException e){
                    ctx.respond("Could not parse integer for role " + role);
                    return;
                }
                rolesMap.put("none", new Roster.RosterRole("none", "None", -1, "none"));
            }

            roster.setRoles(rolesMap);
            roster.setRoleID(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("role").getValue());
            roster.updateSelf();
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "created", ownerID, roster);


            MessageChannel channel = optMessageChannel.get();
            channel.sendMessage("").useComponentsV2().setComponents(roster.asContainer()).queue(message -> {
                roster.setMessageID(message.getId()).updateSelf();
                RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", ownerID, roster);
            });
            ctx.respond("Message sent!");
        } else {
            ctx.respondEmbed(EmbedUtils.error(new Exception("Invalid creation message")));
        }

    }

    @Override
    public String getName() {
        return "modal_roster_create";
    }


}
