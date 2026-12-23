package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;

public class WFMarketFollowItem implements IButtonInteraction {


    @Override
    public void handle(ButtonInteractionContext ctx) {
        Modal.Builder builder = Modal.create(String.format("modal_wf_follow_market_item:%s", ctx.getArg(1)), "Receive alert if under X platinum");
        builder.addComponents(Label.of("Price", TextInput.create("plat_price", TextInputStyle.SHORT).setRequired(true).setMinLength(1).build()));
        ctx.getEvent().replyModal(builder.build()).queue();
    }

    @Override
    public String getName() {
        return "btn_wf_follow_market_item";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
