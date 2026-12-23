package dev.coolbot.bot.interactions.commands.guild;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.db.objects.AuthTokenGrant;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;

import java.text.SimpleDateFormat;
import java.time.ZonedDateTime;

public class GuildTokenListCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ButtonEmbedPaginator.Builder pBuilder = EmbedUtils.getBPbuilder();
        int count = 0;
        EmbedBuilder tmp = null;
        for (AuthToken token : ctx.getGuildConfig().getAuthTokens()) {

            SimpleDateFormat sdf = new SimpleDateFormat("MM-dd-yyyy kk:mm:ss");

            EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
            embedBuilder.setTitle("Token status");
            embedBuilder.addField("Uses", String.valueOf(token.getUses()), true);
            embedBuilder.addField("Max uses", String.valueOf(token.getMaxUses()), true);
            embedBuilder.addField("Enabled", String.valueOf(token.isEnabled()), true);
            embedBuilder.addField("Usable", String.valueOf(token.canUse()), true);
            embedBuilder.addField("Last used", sdf.format(token.getLastUsed()), true);
            StringBuilder description = new StringBuilder();
            description.append("ID: `").append(GeneralUtils.censorString(token.getId())).append("`\nGranted Permissions:\n");
            for (AuthTokenGrant authorizedType : token.getAuthorizedTypes()) {
                description.append("`").append(authorizedType.toString()).append("` - ");
            }

            embedBuilder.setDescription(description.substring(0, description.length() - 2));
            embedBuilder.setColor(6546951);
            embedBuilder.setFooter("Token Viewer - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
            embedBuilder.setTimestamp(ZonedDateTime.now());
            pBuilder.addItems(embedBuilder.build());
            count++;
            tmp = embedBuilder;
        }
        if (count == 0) {
            ctx.respondE("No tokens registered!");
        }
        if (count == 1) {
            ctx.respondEmbed(tmp.build());
        } else {
            ctx.respondE("Sending token message!");

            pBuilder.build().paginate(ctx.getChannel(), 0);
        }

    }

    @Override
    public String getName() {
        return "guild token list";
    }

    @Override
    public String getHelp() {
        return "List all authorization tokens registered to this guild";
    }

}
