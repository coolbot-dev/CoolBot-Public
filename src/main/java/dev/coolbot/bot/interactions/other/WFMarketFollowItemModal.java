package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.interactions.modals.ModalInteraction;

public class WFMarketFollowItemModal implements IModalInteraction {
    @Override
    public void handle(ModalInteractionContext ctx) {
        ModalInteraction modalInteraction = ctx.getModalInteraction();
        UserStorage userStorage = ctx.getUserStorage();
        if (ctx.getValue("plat_price").isPresent()) {
            String platPrice = ctx.getValue("plat_price").get();
            int price = -1;
            try {
                price = Integer.parseInt(platPrice);

                String urlName = ctx.getArg(1);
                userStorage.addAlert(urlName, price).updateSelf();
                ctx.respond(String.format("You will be alerted when **%s** is available for at or below **%s** platinum.", urlName, price));

            } catch (NumberFormatException e) {
                ctx.respondError(e);
            }
        } else {
            ctx.respondEmbed(EmbedUtils.error(new Exception("plat_price not present")));
        }

    }

    @Override
    public String getName() {
        return "modal_wf_follow_market_item";
    }


}
