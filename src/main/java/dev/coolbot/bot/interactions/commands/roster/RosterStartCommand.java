package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.RosterActions;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.*;

public class RosterStartCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String rosterID = ctx.getOptions("rosterid").getAsString();
        Optional<Roster> rosterByID = DBUtils.findRosterByID(rosterID);
        if(rosterByID.isEmpty()){
            ctx.respondE(String.format("Cannot find the roster %s", rosterID));
            return;
        }
        Roster roster = rosterByID.get();
        if(!RosterChecks.canManage(roster, ctx)){
            ctx.respondE("You cannot perform commands on this roster!");
            return;
        }
        ctx.getEvent().deferReply(true).queue();

        Category category = ctx.getOptions("category").getAsChannel().asCategory();
        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultStartCategoryId = feature.getOption("default_start_category").getValue();
        if (!RosterChannelOptions.isAllowedStartCategory(ctx.getGuild(), ctx.getMember(), category.getId(), defaultStartCategoryId)) {
            ctx.respondE("That category is not available for starting this roster.");
            return;
        }

        String res = RosterActions.StartRoster(category, RosterActions.StartPttMode.USE_GROUP_CONFIG, ctx.getGuild(), roster);
        ctx.respond("Channel creation complete, moving members...", true);
        ctx.getChannel().sendMessage(res).queue();
    }

    @Override
    public String getName() {
        return "roster start";
    }

    @Override
    public String getHelp() {
        return "Start a roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "rosterid", "The ID of the roster", true),
                new OptionData(OptionType.CHANNEL, "category", "The category to create channels in", true)
                        .setChannelTypes(ChannelType.CATEGORY),
                new OptionData(OptionType.CHANNEL, "reference", "Channel to copy permissions from", true)
                        .setChannelTypes(ChannelType.VOICE));
    }

}
