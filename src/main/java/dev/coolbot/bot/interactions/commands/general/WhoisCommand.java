package dev.coolbot.bot.interactions.commands.general;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildActivity;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

public class WhoisCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {


        Guild guild = ctx.getGuild();


        GuildConfig gc = GuildsUtils.findGuildByID(guild.getId());


        String id;
        OptionMapping userOption = ctx.getOptions("user");
        OptionMapping userIdOption = ctx.getOptions("userid");
        if (userOption != null) {
            Member member = userOption.getAsMember();
            id = member != null ? member.getId() : ctx.getAuthorId();
        } else if (userIdOption != null) {
            id = userIdOption.getAsString();
        } else {
            id = ctx.getAuthorId();
        }

        UserConfig userConfig = UsersUtils.findUserByID(id);
        UserStorage storage = DBUtils.findStorageById(id);
        User user = ctx.getJDA().getUserById(id);
        if (user == null) {
            ctx.respond("That user does not exist");
            return;
        }
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setAuthor(user.getName(), user.getEffectiveAvatarUrl(), user.getEffectiveAvatarUrl());
        eb.setThumbnail(user.getEffectiveAvatarUrl());

        eb.setFooter("ID: " + user.getId());
        eb.addField("Display name", user.getEffectiveName(), true);
        eb.addField("Username", user.getName(), true);
        eb.addField("Account created", String.format("<t:%s:F>", user.getTimeCreated().toEpochSecond()), true);


        if (userConfig != null) {
            //eb.addField("Money", String.valueOf(userConfig.getMoney()), false);
            eb.addField("Total unique songs", String.valueOf(storage.getSongs().size()), true);
            eb.addField("Last Online Status Change", String.format("<t:%s:R>", userConfig.getLastSeen().toEpochSecond()), true);
        }
        if (GuildsUtils.isUserInGuildByID(guild.getId(), user.getId())) {
            eb.addField("Messages sent (server)", String.valueOf(GuildsUtils.getGuildMessagesFromUserByID(guild.getId(), user.getId())), true);
            Date lastMsg = GuildsUtils.getLastGuildMessageFromUserByID(guild.getId(), user.getId());
            eb.addField("Last message sent (server)", lastMsg != null && lastMsg.getTime() > 0 ? String.format("<t:%s:R>", lastMsg.toInstant().toEpochMilli()/1000) : "Never", true);
            eb.addField("Time spent in VC (server)", GeneralUtils.getUptime(GuildBasicUserStatsUtils.getTimeInVC(guild.getId(), user.getId())), true);
            eb.addField("Joined this server", String.format("<t:%s:F>", ctx.getGuild().getMemberById(user.getId()).getTimeJoined().toEpochSecond()), true);;
        }
        if (ctx.getGuildConfig().getFeature(GuildFeatureType.ACTIVITYMONITOR).isEnabled() && ctx.getMember().hasPermission(Permission.MANAGE_SERVER)){
            Optional<GuildActivity> activity = DBUtils.findGuildActvityByID(guild.getId() + ":" + user.getId());
            activity.ifPresent(guildActivity -> eb.addField("Activity - Inactive count", String.valueOf(guildActivity.getInactiveCount()), true));
        }
        

        eb.setTimestamp(ZonedDateTime.now());

        ctx.respondEmbed(eb.build());


    }

    @Override
    public String getName() {
        return "whois";
    }

    @Override
    public String getHelp() {
        return "Returns information about the specified user\nUsage: /whois user:@user";
    }

    @Override
    public List<OptionData> getOptions() {
        ArrayList<OptionData> optionData = new ArrayList<>();
        optionData.add(new OptionData(OptionType.USER, "user", "The user", false));
        optionData.add(new OptionData(OptionType.STRING, "userid", "The id of another user (must do this way if they are not in this guild)", false));
        return optionData;

    }
}
