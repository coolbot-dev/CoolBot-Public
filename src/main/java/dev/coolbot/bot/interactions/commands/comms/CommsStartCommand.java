package dev.coolbot.bot.interactions.commands.comms;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.coordination.CoordinationService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;

public class CommsStartCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (ctx.getGuild() == null) {
            ctx.respondE("Use this command in a server.");
            return;
        }
        ctx.getEvent().deferReply(true).queue(ignored -> {
            try {
                CommsCommandSupport.Target target = CommsCommandSupport.requireRelayOrRoster(ctx);
                CoordinationService.authorize(ctx.getMember(), target.roster());
                Map<String, Object> state = CoordinationService.INSTANCE.operate(
                        ctx.getGuild().getId(),
                        target.id(),
                        ctx.getMember(),
                        target.roster(),
                        "start",
                        ctx.getEvent().getId(),
                        null
                );
                ctx.replyE(CommsCommandSupport.sessionView("Comms started", target.label(), state));
            } catch (IllegalArgumentException | IllegalStateException | SecurityException | ConcurrentModificationException e) {
                ctx.replyE(CommsCommandSupport.errorView(e.getMessage()));
            } catch (Exception e) {
                Log.logStackTrace(e);
                ctx.replyE(CommsCommandSupport.errorView("Couldn't start this Comms relay. Try again."));
            }
        });
    }

    @Override
    public String getName() {
        return "comms start";
    }

    @Override
    public String getHelp() {
        return "Start a saved Comms relay or a roster's voice coordination.";
    }

    @Override
    public List<OptionData> getOptions() {
        return CommsCommandSupport.relayOrRosterOptions();
    }
}
