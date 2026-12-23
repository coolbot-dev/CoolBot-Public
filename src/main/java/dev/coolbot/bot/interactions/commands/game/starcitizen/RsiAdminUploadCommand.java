package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class RsiAdminUploadCommand extends CommandBase {

    private final RsiCompareConfigService configService = new RsiCompareConfigService();

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }

        if (!ctx.getMember().hasPermission(Permission.MANAGE_SERVER)) {
            ctx.respondE("You need Manage Server permission to upload RSI roster HTML.");
            return;
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (feature == null || !feature.isEnabled()) {
            ctx.respondE("RSI Compare is not enabled in this server.");
            return;
        }

        var attachmentOpt = ctx.getOptions("html");
        if (attachmentOpt == null) {
            ctx.respondE("Please attach an HTML file.");
            return;
        }

        String guildId = ctx.getGuild().getId();
        var attachment = attachmentOpt.getAsAttachment();
        ctx.getEvent().deferReply(true).queue(hook -> {
            attachment.getProxy().download().thenAccept(is -> {
                try {
                    String html = new String(is.readAllBytes());
                    if (html.length() < 100 || !html.toLowerCase().contains("<!doctype") && !html.toLowerCase().contains("<html")) {
                        hook.sendMessage("Invalid HTML file. Please upload the RSI org members page HTML.").setEphemeral(true).queue();
                        return;
                    }

                    RsiCompareConfig config = configService.get(guildId);
                    config.setStoredHtml(html);
                    config.setStoredHtmlAt(System.currentTimeMillis());
                    config.updateSelf();
                    configService.updateCache(guildId, config);

                    hook.sendMessage("Stored. This HTML will be used for the next 7 days or until the next upload. It will not trigger a run.").setEphemeral(true).queue();
                } catch (Exception e) {
                    hook.sendMessage("Failed to read attachment: " + e.getMessage()).setEphemeral(true).queue();
                }
            }).exceptionally(err -> {
                hook.sendMessage("Failed to download attachment.").setEphemeral(true).queue();
                return null;
            });
        });
    }

    @Override
    public String getName() {
        return "rsi admin-upload";
    }

    @Override
    public String getHelp() {
        return "Upload RSI organization roster HTML (admin only)";
    }

    @Override
    public String category() {
        return "Star Citizen";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
                new OptionData(OptionType.ATTACHMENT, "html", "HTML file from RSI org members page", true)
        );
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER);
    }
}
