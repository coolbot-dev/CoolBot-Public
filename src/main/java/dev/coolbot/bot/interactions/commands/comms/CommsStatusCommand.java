package dev.coolbot.bot.interactions.commands.comms;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.coordination.CoordinationService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Map;

public class CommsStatusCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (ctx.getGuild() == null) {
            ctx.respondE("Use this command in a server.");
            return;
        }
        try {
            CommsCommandSupport.Target target = CommsCommandSupport.requireRelayOrRoster(ctx);
            CoordinationService.authorize(ctx.getMember(), target.roster());
            Map<String, Object> state = CoordinationService.INSTANCE.snapshot(ctx.getGuild().getId(), target.id());
            ctx.replyE(CommsCommandSupport.sessionView("Comms status", target.label(), state));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            ctx.replyE(CommsCommandSupport.errorView(e.getMessage()));
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.replyE(CommsCommandSupport.errorView("Couldn't load Comms status. Try again."));
        }
    }

    @Override
    public String getName() {
        return "comms status";
    }

    @Override
    public String getHelp() {
        return "Show the live state of a saved Comms relay or roster voice session.";
    }

    @Override
    public List<OptionData> getOptions() {
        return CommsCommandSupport.relayOrRosterOptions();
    }
}
