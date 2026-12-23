package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.game.starcitizen.SCCompboardCommand;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class SCCompBoardUse implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        UserStorage storage = ctx.getUserStorage();
        storage.useCompboardSet().updateSelf();

        ctx.getMessage().editMessageEmbeds(SCCompboardCommand.getCompboardEmbed(storage).build()).queue();
    }

    @Override
    public String getName() {
        return "sc_comp_use_set";
    }
}
