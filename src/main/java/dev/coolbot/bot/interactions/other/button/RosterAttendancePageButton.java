package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.commands.roster.RosterAttendanceHelper;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;

import java.util.ArrayList;
import java.util.List;

public class RosterAttendancePageButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        Guild guild = ctx.getGuild();
        Member member = ctx.getMember();
        if (guild == null || member == null) {
            ctx.respond("This button only works in a server.", true);
            return;
        }

        String id = ctx.getId();
        String[] parts = id.split(":");
        if (parts.length < 5) {
            ctx.respond("Invalid control.", true);
            return;
        }

        String guildId = parts[1];
        String targetUserId = parts[2];
        String issuerUserId = parts[4];
        if (!ctx.getAuthorId().equals(issuerUserId)) {
            ctx.respond("Only the person who ran `/roster attendance` can use these buttons.", true);
            return;
        }

        if (!guild.getId().equals(guildId)) {
            ctx.respond("This history belongs to another server.", true);
            return;
        }

        int requestedPage;
        try {
            requestedPage = Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            ctx.respond("Invalid page.", true);
            return;
        }

        User targetUser = null;
        try {
            targetUser = ctx.getEvent().getJDA().retrieveUserById(targetUserId).complete();
        } catch (Exception ignored) {
            // Deleted account - pagination still works using snowflake-only lookup
        }
        Member targetMember = guild.getMemberById(targetUserId);

        List<RosterAttendanceHelper.AttendanceRow> rows = RosterAttendanceHelper.loadRows(guildId, targetUserId);
        int totalPages = RosterAttendanceHelper.totalPages(rows.size());
        int page = Math.min(Math.max(0, requestedPage), Math.max(0, totalPages - 1));

        List<RosterAttendanceHelper.AttendanceRow> slice = RosterAttendanceHelper.pageSlice(rows, page);
        MessageEmbed embed = RosterAttendanceHelper.buildEmbed(targetUser, targetMember, targetUserId, slice, page, totalPages, rows.size());

        boolean ephemeral = isEphemeralMessage(ctx.getMessage());
        List<ActionRow> compRows = new ArrayList<>();
        if (!rows.isEmpty()) {
            compRows.add(RosterAttendanceHelper.paginationRow(guildId, targetUserId, page, totalPages, issuerUserId));
        }
        if (!ephemeral && !"0".equals(issuerUserId)) {
            compRows.add(EmbedUtils.delRow(issuerUserId));
        }

        ctx.getEvent().getHook().editOriginalEmbeds(embed)
                .setComponents(compRows)
                .queue();
    }

    private static boolean isEphemeralMessage(Message message) {
        if (message == null) {
            return true;
        }
        try {
            return message.getFlags().contains(Message.MessageFlag.EPHEMERAL);
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public String getName() {
        return RosterAttendanceHelper.BUTTON_PREFIX;
    }
}
