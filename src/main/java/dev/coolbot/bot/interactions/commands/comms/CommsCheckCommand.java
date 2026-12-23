package dev.coolbot.bot.interactions.commands.comms;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.coordination.CoordinationService;
import dev.coolbot.bot.utils.Log;

import java.util.Map;

public class CommsCheckCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (ctx.getGuild() == null) {
            ctx.respondE("Use this command in a server.");
            return;
        }
        try {
            if (!CoordinationService.canManage(ctx.getMember())) {
                throw new SecurityException("You cannot view Comms capacity for this server.");
            }
            Map<String, Object> capacity = CoordinationService.INSTANCE.capacity(ctx.getGuild());
            ctx.replyE(CommsCommandSupport.capacityView(capacity));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            ctx.replyE(CommsCommandSupport.errorView(e.getMessage()));
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.replyE(CommsCommandSupport.errorView("Couldn't check Comms capacity. Try again."));
        }
    }

    @Override
    public String getName() {
        return "comms check";
    }

    @Override
    public String getHelp() {
        return "Check Comms identity capacity and runtime readiness for this server.";
    }
}
