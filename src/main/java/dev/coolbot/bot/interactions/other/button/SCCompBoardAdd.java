package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.game.starcitizen.SCCompboardCommand;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class SCCompBoardAdd implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        String boardNum = ctx.getArg(1);
        UserStorage storage = ctx.getUserStorage();
        if(boardNum.equals("checkmate")){
            storage.incrementCompboard(1);
            storage.incrementCompboard(2);
            storage.incrementCompboard(3).updateSelf();
        } else if(boardNum.equals("orbituary")){
            storage.incrementCompboard(4);
            storage.incrementCompboard(7).updateSelf();
        } else if(boardNum.equals("ruin")){
            storage.incrementCompboard(5);
            storage.incrementCompboard(6).updateSelf();

        } else {
            storage.incrementCompboard(Integer.parseInt(boardNum)).updateSelf();
        }




        ctx.getMessage().editMessageEmbeds(SCCompboardCommand.getCompboardEmbed(storage).build()).queue();
    }

    @Override
    public String getName() {
        return "sc_comp_add";
    }
}
