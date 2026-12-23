package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.db.objects.AuthTokenGrant;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.text.SimpleDateFormat;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

public class GuildTokenViewCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthToken token = FeatureAuthUtils.findFeatureAuth(ctx.getOptions("token").getAsString());
        if (!token.isValid()) {
            ctx.respondE("That token is not valid!");
            return;
        }
        if (ctx.getGuildConfig().getAuthTokenByID(token.getId()).isEmpty()) {
            ctx.respondE("This guild does not have that token registered!");
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("MM-dd-yyyy kk:mm:ss");

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setTitle("Token status");
        embedBuilder.addField("ID", GeneralUtils.censorString(token.getId()), true);
        embedBuilder.addField("Uses", String.valueOf(token.getUses()), true);
        embedBuilder.addField("Max uses", String.valueOf(token.getMaxUses()), true);
        embedBuilder.addField("Enabled", String.valueOf(token.isEnabled()), true);
        embedBuilder.addField("Usable", String.valueOf(token.canUse()), true);
        embedBuilder.addField("Last used", sdf.format(token.getLastUsed()), true);
        StringBuilder description = new StringBuilder("Granted permissions:\n");
        for (AuthTokenGrant authorizedType : token.getAuthorizedTypes()) {
            description.append("`").append(authorizedType.toString()).append("` - ");
        }

        embedBuilder.setDescription(description.substring(0, description.length() - 2));
        embedBuilder.setColor(6546951);
        embedBuilder.setFooter("Token Viewer - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        embedBuilder.setTimestamp(ZonedDateTime.now());
        ctx.respondE("Sending token message!");
        ctx.getChannel().sendMessageEmbeds(embedBuilder.build()).queue();
    }

    @Override
    public String getName() {
        return "guild token view";
    }

    @Override
    public String getHelp() {
        return "View an authorization token";
    }

    @Override
    public List<OptionData> getOptions() {
        List<Command.Choice> choices = new ArrayList<>();
        for (AuthTokenGrant value : AuthTokenGrant.values()) {
            choices.add(new Command.Choice(value.toString(), value.toString()));
        }
        return List.of(new OptionData(OptionType.STRING, "token", "The token to adjust the permissions for", true));
    }

    @Override
    public String category() {
        return "Guild";
    }
}
