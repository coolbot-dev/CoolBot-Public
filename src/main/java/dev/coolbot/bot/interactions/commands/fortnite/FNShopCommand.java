package dev.coolbot.bot.interactions.commands.fortnite;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.utils.fortnite.FNShop;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class FNShopCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!Bot.config.isFnCommands() || Bot.config.getFNAPIKey().isBlank()) {
            ctx.respondE("Fortnite commands are not enabled or the API key is missing");
            return;
        }


        ctx.getEvent().deferReply().queue();
        FNShop shop = FNUtils.getShop();
        boolean embed = false;
        try {
            embed = ctx.getOptions("embed").getAsBoolean();
        } catch (Exception ignored) {

        }
        String type = "ALL";
        try {
            type = ctx.getOptions("type").getAsString();
        } catch (Exception ignored) {

        }
        if (shop == null) {
            ctx.respond("There was an error processing the response from the data API!");
        }

        if (!embed) {
            StringBuilder sb = new StringBuilder();
            sb.append("### Currently available in the shop\n");
            for (FNShop.FNShopItem item : shop.getRoyaleItems(type)) {
                sb.append(item.toString()).append("\n");
            }
            ctx.getEvent().getHook().sendMessage(sb.toString()).queue();
            return;
        }

        ButtonEmbedPaginator.Builder pbuilder = EmbedUtils.getBPbuilder();
        for (FNShop.FNShopItem item : shop.getRoyaleItems(type)) {
            pbuilder.addItems(item.toEmbed());
        }
        pbuilder.build().paginate(ctx.getHook(), 1);


    }

    @Override
    public String getName() {
        return "fn shop";
    }

    @Override
    public String getHelp() {
        return "Returns the current Fortnite shop items (Royale Originals only)";
    }

    @Override
    public String category() {
        return "Fortnite";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.BOOLEAN, "embed", "Send the message as a paginated embed, or text", false),
                new OptionData(OptionType.STRING, "type", "The type of item to list", false)
                        .addChoice("Outfit", "Outfit")
                        .addChoice("Glider", "Glider")
                        .addChoice("Harvesting Tool", "Harvesting Tool")
                        .addChoice("Item Bundle", "Item Bundle")
                        .addChoice("Emote", "Emote"));
    }
}
