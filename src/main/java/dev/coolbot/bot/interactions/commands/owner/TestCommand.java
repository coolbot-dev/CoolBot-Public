package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.TrackrPublish;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.utils.fortnite.FNShop;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

public class TestCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Document trackrDoc = DBUtils.getDBObjectByCollAndID("trackr", ctx.getOptions("string").getAsString());
        TrackrKill trackrKill = GsonUtils.getGson().fromJson(trackrDoc.toJson(), TrackrKill.class);
        new TrackrPublish(trackrKill).run();
        ctx.respondE("Ran");
    }


    @Override
    public String getName() {
        return "owner test";
    }

    @Override
    public String category() {
        return "Owner";
    }

    @Override
    public String getHelp() {
        return "Test command\nUsage: /test";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "string", "a string"));
    }
}
