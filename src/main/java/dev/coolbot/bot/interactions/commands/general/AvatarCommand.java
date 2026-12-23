package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class AvatarCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        User user = ctx.getUser();
        try {
           user = ctx.getOptions("user").getAsUser();
        } catch (Exception e){

        }
        String globalAvatarURL = user.getAvatarUrl();
        String serverAvatarURL = user.getEffectiveAvatarUrl();
        if(globalAvatarURL.equals(serverAvatarURL)){
            ctx.respond(String.format("Avatar: \n%s", globalAvatarURL));
        } else {
            ctx.respond(String.format("Server Avatar:\n%s\nGlobal Avatar:\n%s", serverAvatarURL, globalAvatarURL));
        }
    }

    @Override
    public String getName() {
        return "avatar";
    }

    @Override
    public String getHelp() {
        return "Get the CDN URL of a users avatar";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user"));
    }
}
