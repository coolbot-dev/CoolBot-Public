package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;

public class UnoJoinButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String gameID = ctx.getArg(2);
        String ownerID = ctx.getArg(3);
        String userId = ctx.getAuthorId();

        UnoGame game = UnoUtils.findUnoByID(gameID);
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }

        if (game.state != GameState.WAITING) {
            ctx.respond("This game has already started!");
            return;
        }

        if (game.getPlayer(userId) != null) {
            ctx.respond("You have already joined this game!");
            return;
        }

        // Check balance and deduct bet
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.getBalance() < game.betAmount) {
            ctx.respond(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to join this game.", 
                    profile.getBalance() / 100.0, game.betAmount / 100.0));
            return;
        }
        
        profile.subtractBalance(game.betAmount);
        EconProfileUtils.updateEconProfile(profile);

        // Add player to game
        Guild guild = Bot.jda.getGuildById(game.guildID);
        if (guild == null) {
            ctx.respond("Guild not found.");
            return;
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            ctx.respond("Member not found.");
            return;
        }

        game.setPlayer(new UnoPlayer(member));
        game.addPlayerBet(userId, game.betAmount);
        UnoUtils.addUnoToDB(game);

        // Update message
        TextChannel channel = guild.getTextChannelById(game.channelID);
        if (channel == null) {
            ctx.respond("Channel not found.");
            return;
        }

        if (game.messageID == null || game.messageID.isEmpty()) {
            ctx.respond("Game message ID is missing.");
            return;
        }

        channel.retrieveMessageById(game.messageID).queue(message -> {
            if (message == null) {
                ctx.respond("Game message not found.");
                return;
            }

            StringBuilder playersText = new StringBuilder("## Uno\n\n**Bet:** $").append(String.format("%,.2f", game.betAmount / 100.0)).append(" per player\n\n**Players:**\n");
            for (UnoPlayer p : game.players) {
                Member m = guild.getMemberById(p.snowflakeID);
                String name = m != null ? m.getEffectiveName() : p.snowflakeID;
                playersText.append("- ").append(name).append("\n");
            }
            playersText.append("\nClick Join to participate!");

            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(playersText.toString()));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));

            // Enable start button if owner and at least 2 players
            boolean canStart = game.players.size() >= 2;
            Button startButton = Button.primary("uno:start:" + gameID + ":" + ownerID, "Start Game");
            if (!canStart) {
                startButton = startButton.asDisabled();
            }
            children.add(ActionRow.of(
                Button.success("uno:join:" + gameID + ":" + ownerID, "Join Game"),
                startButton
            ));

            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });

        ctx.respond("You joined the game! Bet of **$" + String.format("%,.2f", game.betAmount / 100.0) + "** deducted.", true);
    }

    @Override
    public String getName() {
        return "uno:join";
    }
}

