package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.Permission;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

public class RsiLinkCommand extends CommandBase {

    private static final Random RANDOM = new Random();
    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final RsiLinkRepository rsiLinkRepo = new RsiLinkRepository();

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (feature == null || !feature.isEnabled()) {
            ctx.respondE("RSI Compare is not enabled in this server.");
            return;
        }

        String guildId = ctx.getGuild().getId();
        String discordUserId = ctx.getAuthorId();

        String code = generateCode();
        rsiLinkRepo.createPending(discordUserId, guildId, code);

        String instructions = "Copy the full text from the codeblock (including CoolBot:) and add it to your RSI profile bio: ```CoolBot: " + code + "```\n" +
                "Then click the button below to verify your RSI account. The code can be removed after verification is complete.";

        ctx.respond(instructions, true, null, List.of(
                Button.primary("rsi_verify:" + guildId + ":" + discordUserId, "Verify my RSI account")
        ));
    }

    private static String generateCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        }
        return sb.toString();
    }

    @Override
    public String getName() {
        return "rsi link";
    }

    @Override
    public String getHelp() {
        return "Link your RSI and Discord profiles";
    }

    @Override
    public String category() {
        return "Star Citizen";
    }

    @Override
    public List<OptionData> getOptions() {
        return new ArrayList<>();
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.ENABLED;
    }
}
