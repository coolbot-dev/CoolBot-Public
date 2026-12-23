package dev.coolbot.bot.interactions.context.handler;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.context.general.*;
import dev.coolbot.bot.utils.exceptions.CommandDoesNotExistException;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.interactions.IntegrationType;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.internal.interactions.CommandDataImpl;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;
import static dev.coolbot.bot.utils.Log.logInfo;

public class MessageInteractionHandler {

    private final List<IMessageInteraction> interactions = new ArrayList<>();
    List<SlashCommandData> interactionData = new ArrayList<>();


    public MessageInteractionHandler() {
        logInfo("MessageInteractionHandler startup!");

        addInteraction(new StealInteraction());
        addInteraction(new ConvertToEmbedInteraction());
        addInteraction(new QuoteInteraction());
        addInteraction(new AddAsTodoInteraction());


        Bot.globalInteractionsManager.globalInteractionsData.addAll(interactionData);
        logInfo("Interaction manager initialization complete, added " + interactionData.size() + " interactions");
    }


    private void addInteraction(IMessageInteraction cmd) {
        boolean nameFound = this.interactions.stream().anyMatch((it) -> it.getName().equalsIgnoreCase(cmd.getName()));

        if (nameFound) {
            throw new IllegalArgumentException("A command with this name already exists!");
        }
        interactions.add(cmd);



        interactionData.add(new CommandDataImpl(Command.Type.MESSAGE, cmd.getName())
                .setIntegrationTypes(cmd.isGuildInteraction() ? IntegrationType.GUILD_INSTALL : IntegrationType.USER_INSTALL));
    }


    @Nullable
    public IMessageInteraction getInteraction(String name) {

        for (IMessageInteraction cmd : this.interactions) {
            boolean thisCommand = name.equals(cmd.getName());
            if (thisCommand) {
                return cmd;
            }
        }

        return null;
    }

    public List<IMessageInteraction> getInteractions() {
        return interactions;
    }

    public void handle(MessageContextInteractionEvent event) throws CommandFailedExecutionException, CommandDoesNotExistException {

        IMessageInteraction cmd;

        cmd = this.getInteraction(event.getFullCommandName());


        if (cmd == null) {
            throw new CommandDoesNotExistException();
        }
        event.deferReply().setEphemeral(true).queue();
        GuildConfig guildConfig = findGuildByID(event.getGuild().getId());

        if (cmd.isGuildInteraction() && !event.isFromGuild()) {
            event.reply("This command only works in a guild!").setEphemeral(true).queue();
            return;
        }

        MessageInteractionContext ctx = new MessageInteractionContext(event);
        cmd.handle(ctx);
    }


}

