package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class UnoTurn implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to press this button.");
            return;
        }
        String gameID = ctx.getArg(2);


        UnoGame game = UnoUtils.findUnoByID(gameID);

        if (game.stopQueued) {
            game.state = GameState.ENDED;
            game.updateGameMessage("The game has been stopped", false);
            game.updateSelf();
        }

        UnoPlayer currentPlayer = game.getNextPlayer();
        TextChannel channel;
        Guild guild = null;

        guild = Bot.jda.getGuildById(game.guildID);
        // If either the guild or channel are not found, it is not possible to retrieve the message
        if (guild == null) {
            throw new NullPointerException("Guild not found!");
        }
        channel = guild.getTextChannelById(game.channelID);
        if (channel == null) {
            throw new NullPointerException("Channel not found!");
        }

        channel.retrieveMessageById(game.messageID).queue(message -> {
                    boolean plus2LastPlayed = game.lastPlayed.type.equals(UnoGame.UnoCardType.PLUS2);
                    boolean wild4LastPlayed = game.lastPlayed.type.equals(UnoGame.UnoCardType.WILD_DRAW);
                    if ((plus2LastPlayed || wild4LastPlayed) && !game.hasPlusBeenDrawn) {
                        boolean forceDraw = true;
                        if (plus2LastPlayed) {
                            forceDraw = !currentPlayer.hasCardOfType(UnoGame.UnoCardType.PLUS2);
                        } else {
                            forceDraw = !currentPlayer.hasCardOfType(UnoGame.UnoCardType.WILD_DRAW);
                        }

                        if (forceDraw) {
                            game.drawCard(currentPlayer, game.curPlusStack);
                            ctx.getEvent().reply("You had no + cards to stack! You were forced to draw " + game.curPlusStack + " cards!")
                                    .setEphemeral(true)
                                    .queue(m -> m.deleteOriginal().queueAfter(5, TimeUnit.SECONDS));

                            game.updateGameMessage(currentPlayer.getName() + " drew " + game.curPlusStack + " cards", true);

                            game.hasPlusBeenDrawn = true;
                            game.curPlusStack = 0;
                            game.setPlayer(currentPlayer);
                            game.updateSelf();
                            return;
                        }
                    }
                    // Remove the button so other players don't see while the current player is taking their turn

                    // Assemble the your cards are message
                    StringBuilder sb = new StringBuilder();
                    sb.append("## Your Turn\n\n");
                    sb.append("**Top Card:** ").append(game.lastPlayed().toString()).append("\n\n");
                    sb.append("**Your Cards:**\n");
                    List<UnoGame.UnoCard> cards = currentPlayer.getCards();
                    for (UnoGame.UnoCard card : cards) {
                        sb.append("- ").append(card).append("\n");
                    }

                    List<UnoGame.UnoCard> validCards = game.getValidCardsToPlay(currentPlayer);

                    List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
                    children.add(TextDisplay.of(sb.toString()));
                    children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));

                    if (validCards.size() > 0) {
                        // If we have any valid cards, assemble a SSM with only the valid cards visible
                        List<SelectOption> validOptions = new ArrayList<>();
                        for (UnoGame.UnoCard unoCard : validCards) {
                            validOptions.add(SelectOption.of(unoCard.toString(), unoCard.cardID));
                        }

                        String ssmID = "uno:csm:" + gameID + ":" + currentPlayer.snowflakeID;
                        StringSelectMenu selectMenu = StringSelectMenu.create(ssmID)
                                .addOptions(validOptions)
                                .setPlaceholder("Select a card to play")
                                .setRequiredRange(1, 1)
                                .build();

                        children.add(ActionRow.of(selectMenu));
                        children.add(TextDisplay.of("Or click Draw to draw cards until you get a playable one:"));
                        children.add(ActionRow.of(
                            Button.danger("uno:play:" + gameID + ":" + currentPlayer.snowflakeID, "Draw")
                        ));
                    } else {
                        // No playable cards, must draw
                        children.add(TextDisplay.of("You do not have any playable cards. Click the button to draw until you get a playable card:"));
                        children.add(ActionRow.of(
                            Button.danger("uno:play:" + gameID + ":" + currentPlayer.snowflakeID, "Draw")
                        ));
                    }

                    Container container = Container.of(children);
                    ctx.getEvent().getHook().sendMessageComponents(container).useComponentsV2().setEphemeral(true).queue();
                }
        );
    }

    @Override
    public String getName() {
        return "uno:startTurn";
    }
}
