package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.PendingRosterPublishStore;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.Optional;

/**
 * Handles ai_roster_confirm_publish:requestId and ai_roster_cancel_publish:requestId.
 * On confirm: publish roster to channel and resume thread. On cancel: resume with cancelled message.
 */
public class AIRosterPublishButton implements IButtonInteraction {

    private static final String PREFIX_CONFIRM = "ai_roster_confirm_publish:";
    private static final String PREFIX_CANCEL = "ai_roster_cancel_publish:";

    @Override
    public String getName() {
        return "ai_roster_";
    }

    @Override
    public boolean canDefer() {
        return true;
    }

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String buttonId = ctx.getId();
        boolean isConfirm = buttonId.startsWith(PREFIX_CONFIRM);
        boolean isCancel = buttonId.startsWith(PREFIX_CANCEL);
        if (!isConfirm && !isCancel) {
            ctx.respond("Unknown action.", true);
            return;
        }
        String requestId = isConfirm ? buttonId.substring(PREFIX_CONFIRM.length()) : buttonId.substring(PREFIX_CANCEL.length());
        if (requestId.isBlank()) {
            ctx.respond("Invalid button.", true);
            return;
        }
        PendingRosterPublishStore.Entry entry = PendingRosterPublishStore.getInstance().get(requestId);
        if (entry == null) {
            ctx.respond("This request has expired. Ask the AI again to publish a roster.", true);
            return;
        }
        if (!entry.pending.userId.equals(ctx.getAuthorId())) {
            ctx.respond("Only the user who requested this can confirm or cancel.", true);
            return;
        }
        // Disable preview buttons immediately to prevent duplicate actions from rapid clicks.
        clearPreviewButtons(ctx);
        if (isCancel) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Publish cancelled. Would you like to refine anything (name, time, description, channel) and try again?");
            ctx.respond("Cancelled. You can ask the AI to refine and regenerate the preview.", true);
            return;
        }
        // Confirm: load roster, publish to channel, resume
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(entry.pending.rosterId);
        if (rosterOpt.isEmpty()) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Roster no longer exists. Publish aborted.");
            ctx.respond("Roster not found.", true);
            return;
        }
        Roster roster = rosterOpt.get();
        if (!roster.getGuildID().equals(entry.pending.guildId)) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Roster is from another server. Publish aborted.");
            ctx.respond("Invalid roster.", true);
            return;
        }
        var guild = Bot.jda.getGuildById(entry.pending.guildId);
        if (guild == null) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Server not found. Publish aborted.");
            ctx.respond("Guild not found.", true);
            return;
        }
        var member = guild.getMemberById(ctx.getAuthorId());
        if (member == null || !RosterChecks.canManage(roster, member)) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("You don't have permission to publish this roster.");
            ctx.respond("Insufficient permissions.", true);
            return;
        }
        TextChannel channel = guild.getTextChannelById(entry.pending.channelId);
        if (channel == null) {
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Publish channel no longer exists. Publish aborted.");
            ctx.respond("Channel not found.", true);
            return;
        }
        try {
            roster.setDraft(false);
            roster.setChannelID(entry.pending.channelId);
            Message message = channel.sendMessage("").useComponentsV2().setComponents(roster.asContainer()).complete();
            roster.setMessageID(message.getId());
            roster.updateSelf();
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", ctx.getAuthorId(), roster);
        } catch (Exception e) {
            Log.logStackTrace(e);
            PendingRosterPublishStore.getInstance().remove(requestId);
            entry.resumer.resumeWithResult("Failed to publish: " + e.getMessage());
            ctx.respond("Failed to publish roster.", true);
            return;
        }
        PendingRosterPublishStore.getInstance().remove(requestId);
        entry.resumer.resumeWithResult("Published! The roster **" + (roster.getName() != null ? roster.getName() : "event") + "** is now live in " + channel.getAsMention() + ".");
        ctx.respond("Published successfully!", true);
    }

    private static void clearPreviewButtons(ButtonInteractionContext ctx) {
        try {
            ctx.getEvent().editMessage(ctx.getMessage().getContentRaw()).setComponents().queue();
        } catch (Exception ignored) {
        }
    }
}
