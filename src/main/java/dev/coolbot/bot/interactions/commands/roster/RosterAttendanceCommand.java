package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class RosterAttendanceCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null || ctx.getMember() == null) {
            ctx.respondE("This command only works in a guild.");
            return;
        }

        if (!RosterChecks.canCreate(ctx.getGuild().getId(), ctx.getMember())) {
            ctx.respondE("You need roster **create** or **manage** permissions to use this command.");
            return;
        }

        OptionMapping memberOpt = ctx.getOptions("member");
        OptionMapping useridOpt = ctx.getOptions("userid");

        User targetUser = null;
        Member targetMember = null;
        String targetUserId;

        if (memberOpt != null) {
            User u = memberOpt.getAsUser();
            if (u == null) {
                ctx.respondE("Could not resolve that user.");
                return;
            }
            targetUser = u;
            targetMember = memberOpt.getAsMember();
            targetUserId = targetUser.getId();
        } else if (useridOpt != null) {
            String normalized = RosterAttendanceHelper.normalizeUserSnowflake(useridOpt.getAsString());
            if (normalized == null) {
                ctx.respondE("Invalid **userid**. Use a numeric Discord snowflake (17-22 digits), or a mention.");
                return;
            }
            targetUserId = normalized;
            targetMember = ctx.getGuild().getMemberById(normalized);
            try {
                targetUser = ctx.getJDA().retrieveUserById(normalized).complete();
            } catch (Exception ignored) {
                // Deleted or otherwise unreachable via API - archives & feedback still use this snowflake
            }
        } else {
            ctx.respondE("Provide **member** or **userid** (for users who left the server).");
            return;
        }

        boolean ephemeral = true;
        OptionMapping ep = ctx.getOptions("ephemeral");
        if (ep != null) {
            ephemeral = ep.getAsBoolean();
        }

        String guildId = ctx.getGuild().getId();
        List<RosterAttendanceHelper.AttendanceRow> rows = RosterAttendanceHelper.loadRows(guildId, targetUserId);
        int totalPages = RosterAttendanceHelper.totalPages(rows.size());
        List<RosterAttendanceHelper.AttendanceRow> page = RosterAttendanceHelper.pageSlice(rows, 0);

        MessageEmbed embed = RosterAttendanceHelper.buildEmbed(targetUser, targetMember, targetUserId, page, 0, totalPages, rows.size());

        var reply = ctx.getEvent().replyEmbeds(embed).setEphemeral(ephemeral);
        if (!rows.isEmpty()) {
            reply = reply.addComponents(RosterAttendanceHelper.paginationRow(guildId, targetUserId, 0, totalPages,
                    ctx.getEvent().getUser().getId()));
        }
        if (!ephemeral) {
            reply = reply.addComponents(EmbedUtils.delRow(ctx.getEvent().getUser().getId()));
        }
        reply.queue();
    }

    @Override
    public String getName() {
        return "roster attendance";
    }

    @Override
    public String getHelp() {
        return "Archived roster attendance and feedback for someone. Requires roster create or manage roles (server owners always allowed).";
    }

    @Override
    public String category() {
        return "Roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
                new OptionData(OptionType.USER, "member", "Member to show attendance for", false),
                new OptionData(OptionType.STRING, "userid", "Discord user ID if they left the server (snowflake)", false),
                new OptionData(OptionType.BOOLEAN, "ephemeral", "Only show the response to you (default: true)", false)
        );
    }
}

