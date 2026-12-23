package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareReportRepository;
import dev.coolbot.bot.services.rsi.RsiCompareService;
import dev.coolbot.bot.utils.DashboardUrls;
import dev.coolbot.bot.utils.RsiCompareDailyRunnable;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

/**
 * Handles rsi_compare_approve:{reportId} applies pending role changes and updates the message.
 */
public class RsiCompareApproveButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String reportId = ctx.getArg(1);
        if (reportId == null || reportId.isBlank()) {
            ctx.respond("Invalid button.", true);
            return;
        }

        Guild guild = ctx.getGuild();
        if (guild == null) {
            ctx.respond("This must be used in a server.", true);
            return;
        }

        GuildConfig guildConfig = ctx.getGuildConfig();
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (!feature.isEnabled()) {
            ctx.respond("RSI Compare is not enabled.", true);
            return;
        }

        Member member = ctx.getMember();
        boolean hasManage = member != null && member.hasPermission(net.dv8tion.jda.api.Permission.MANAGE_SERVER);
        var viewRoleIds = feature.getOption("view_role").getValues();
        boolean hasViewRole = false;
        if (viewRoleIds != null && !viewRoleIds.isEmpty()) {
            for (String roleId : viewRoleIds) {
                if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
                Role role = guild.getRoleById(roleId);
                if (role != null && member != null && member.getRoles().contains(role)) {
                    hasViewRole = true;
                    break;
                }
            }
        }
        if (!hasManage && !hasViewRole) {
            ctx.respond("You don't have permission to approve role changes.", true);
            return;
        }


        RsiCompareReportRepository repo = new RsiCompareReportRepository();
        RsiCompareReport report = repo.getByReportId(guild.getId(), reportId);
        if (report == null) {
            ctx.respond("Report not found.", true);
            return;
        }

        if (report.getPendingRoleChanges().isEmpty()) {
            ctx.respond("No pending role changes to apply.", true);
            return;
        }

        // Handler already deferred with deferReply().setEphemeral(true), use getHook(), do NOT defer again
        var hook = ctx.getEvent().getHook();
        try {
            RsiCompareService compareService = new RsiCompareService();
            compareService.applyPendingRoleChanges(guild, report, null);
            report.setPendingRoleChanges(new java.util.ArrayList<>());
            report.updateSelf();
        } catch (Exception e) {
            hook.editOriginal("Failed to apply role changes: " + e.getMessage()).queue();
            return;
        }

        String dashboardUrl = DashboardUrls.compareReport(guild.getId(), reportId);
        var container = RsiCompareDailyRunnable.buildReportContainerApplied(report, dashboardUrl);

        ctx.getEvent().getMessage().editMessage("").useComponentsV2().setComponents(container).queue(
                m -> hook.editOriginal("Role changes applied successfully.").queue(),
                err -> hook.editOriginal("Role changes applied, but failed to update the message.").queue()
        );
    }

    @Override
    public String getName() {
        return "rsi_compare_approve";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}
