package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.IntegrationType;

import java.util.Set;

public class GenericBaseCommand extends CommandBase {
    String name;
    String category;
    Set<IntegrationType> integrationType;

    public GenericBaseCommand(String name, String category) {
        this.name = name;
        this.category = category;
        this.integrationType = Set.of(IntegrationType.GUILD_INSTALL);
    }
    public GenericBaseCommand(String name, String category, Set<IntegrationType> integrationType) {
        this.name = name;
        this.category = category;
        this.integrationType = integrationType;
    }


    public GenericBaseCommand(String name) {
        this.name = name;
        this.category = null;
        this.integrationType = Set.of(IntegrationType.GUILD_INSTALL);
    }

    public static GenericBaseCommand of(String name, String category) {
        return new GenericBaseCommand(name, category);
    }

    public static GenericBaseCommand of(String name) {
        return of(name, null);
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.respond("How did you get here?");
    }

    @Override
    public String getName() {
        if(name == null){
            Log.debug("Null base command name!");
            name = String.valueOf(this.hashCode());
        }
        return name;
    }

    @Override
    public String getHelp() {
        return name + " base command, Usage: /" + name;
    }

    @Override
    public String category() {
        if (category == null) {
            return "General";
        } else {
            return category;
        }
    }

    @Override
    public Set<IntegrationType> getintegrationTypes() {
        return integrationType;
    }
}
