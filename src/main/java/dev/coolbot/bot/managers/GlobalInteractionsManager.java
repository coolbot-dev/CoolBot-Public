package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.HybridCommandHandler;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionHandler;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.ArrayList;
import java.util.List;

public class GlobalInteractionsManager {
    public List<SlashCommandData> globalInteractionsData;
    public HybridCommandHandler slashCommandHandler;
    public MessageInteractionHandler messageInteractionHandler;

    public GlobalInteractionsManager() {
    }

    public void init() {
        this.globalInteractionsData = new ArrayList<>();
        this.slashCommandHandler = new HybridCommandHandler();
        this.messageInteractionHandler = new MessageInteractionHandler();

        Log.info("Updating interaction data with Discord! (GlobalInteractionsManager");
        Bot.jda.updateCommands().addCommands(globalInteractionsData).queue(e -> {
            RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
            Log.format(LogLevel.INFO, "Interaction data update complete at %s ms, all systems GO", bean.getUptime());
        });
    }
}
