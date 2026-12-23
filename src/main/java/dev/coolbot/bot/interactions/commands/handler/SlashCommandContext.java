package dev.coolbot.bot.interactions.commands.handler;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.components.ActionComponent;
import net.dv8tion.jda.api.components.MessageTopLevelComponent;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.entities.emoji.RichCustomEmoji;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.modals.Modal;
import net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction;
import net.dv8tion.jda.api.utils.FileUpload;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import net.dv8tion.jda.internal.utils.Checks;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class SlashCommandContext {
    private final SlashCommandInteractionEvent event;

    /**
     * Represents a context for a slash command.
     *
     * @param event the SlashCommandInteractionEvent representing the interaction event
     */
    public SlashCommandContext(SlashCommandInteractionEvent event) {
        Checks.notNull(event, "event");

        this.event = event;
    }

    public Guild getGuild() {
        return this.event.getGuild();
    }

    public MessageChannelUnion getChannel() {
        return this.event.getChannel();
    }

    public User getAuthor() {
        return this.event.getUser();
    }

    public JDA getJDA() {
        return event.getJDA();
    }

    public SlashCommandInteractionEvent getEvent() {
        return this.event;
    }

    /**
     * Sends a response message.
     *
     * @param message    the message to send
     * @param ephemeral  whether the message should be ephemeral (only visible to the user who triggered the command)
     * @param action     the action to perform after sending the message (optional)
     * @param components the list of item components to include in the message (optional)
     */
    public void respond(String message, boolean ephemeral, Consumer<InteractionHook> action, List<ActionRowChildComponent> components) {

        boolean hasComps = components != null;

        if (message.length() < 2000) {
            try {
                if (hasComps) {
                    if (event.isAcknowledged()) {
                        event.getHook().sendMessage(message).setEphemeral(ephemeral).addComponents(ActionRow.of(components)).queue();
                    } else {
                        event.reply(message).setEphemeral(ephemeral).addComponents(ActionRow.of(components)).queue(action);
                    }

                } else {
                    if (event.isAcknowledged()) {
                        event.getHook().sendMessage(message).setEphemeral(ephemeral).queue();
                    } else {
                        event.reply(message).setEphemeral(ephemeral).queue(action);
                    }

                }

                return;
            } catch (Exception e) {
                if (event.isAcknowledged()) {
                    event.getHook().sendMessage("There was an sending the message! Please report this [issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
                } else {
                    event.reply("There was an sending the message! Please report this [issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
                }

            }
        }

        String directory = Bot.config.getDirectory() + Bot.fileSep + "MiscLongMessages";


        String songsPath = directory + Bot.fileSep + event.getUser().getName() + "-response" + ".txt";
        File txtFile = new File(songsPath);
        try {
            txtFile.createNewFile();
        } catch (IOException e) {
            logStackTrace(e);
            respond("There was an error!");
            return;
        }
        PrintStream write = null;
        try {
            write = new PrintStream(txtFile);
        } catch (FileNotFoundException e) {
            logStackTrace(e);
            event.reply("There was an error sending the message!").setEphemeral(true).queue(action);
            return;
        }
        write.print(message);
        write.close();
        if (hasComps) {
            if (event.isAcknowledged()) {
                event.getHook().sendFiles(FileUpload.fromData(txtFile)).setEphemeral(ephemeral).addComponents(ActionRow.of(components)).queue();
            } else {
                event.replyFiles(FileUpload.fromData(txtFile)).setEphemeral(ephemeral).addComponents(ActionRow.of(components)).queue(action);
            }

        } else {
            if (event.isAcknowledged()) {
                event.getHook().sendFiles(FileUpload.fromData(txtFile)).setEphemeral(ephemeral).queue();
            } else {
                event.replyFiles(FileUpload.fromData(txtFile)).setEphemeral(ephemeral).queue(action);
            }

        }

    }

    public void respondHook() {

    }

    public void respond(String message) {
        respond(message, false, null, null);
    }

    public void respond(String message, boolean ephemeral) {
        respond(message, ephemeral, null, null);
    }

    public void respond(String message, Consumer<InteractionHook> action) {
        respond(message, false, action, null);
    }

    public void respond(String message, Consumer<InteractionHook> action, List<ActionRowChildComponent> components) {
        respond(message, false, action, components);
    }

    public void respondFormat(String message, Object... data) {
        message = message.formatted(data);
        respond(message);
    }

    public InteractionHook getHook() {
        return event.getHook();
    }

    public void respondEmbed(MessageEmbed embed, boolean ephemeral) {

        if(event.isAcknowledged()){
            event.getHook().sendMessageEmbeds(embed).queue();
            return;
        }

        if (embed.getTimestamp() == null) {
            embed = EmbedUtils.withTimeOfNow(embed);
        }
        ReplyCallbackAction replyCallbackAction = event.replyEmbeds(embed)
                .setEphemeral(ephemeral);
        if (!ephemeral) {
            replyCallbackAction.addComponents(ActionRow.of(new ButtonImpl("embed_del:" + event.getUser().getId(), "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\uD83D\uDDD1"))));
        }
        replyCallbackAction.queue();
    }

    public void respondEmbed(MessageEmbed embed) {
        respondEmbed(embed, false);
    }


    public boolean isFromGuild() {
        return event.getIntegrationOwners().isGuildIntegration() && event.getGuild() != null;
    }

    public User getSelfUser() {
        return this.getJDA().getSelfUser();
    }

    public User getUser() {
        return this.event.getUser();
    }

    public Member getSelfMember() {
        return this.event.getGuild().getSelfMember();
    }

    public Member getMember() {
        return this.event.getMember();
    }

    public void sendTyping() {
        event.getChannel().sendTyping().queue();
    }

    public void reply(String message) {
        event.reply(message).queue();
    }

    /** Ephemeral Components V2 reply. Uses the interaction hook if already acknowledged. */
    public void replyE(MessageTopLevelComponent... components) {
        reply(true, components);
    }

    /** Components V2 reply. Uses the interaction hook if already acknowledged. */
    public void reply(boolean ephemeral, MessageTopLevelComponent... components) {
        Checks.notNull(components, "components");
        Checks.notEmpty(components, "components");
        if (event.isAcknowledged()) {
            event.getHook().editOriginalComponents(components).useComponentsV2().queue();
            return;
        }
        event.reply("").useComponentsV2().setComponents(components).setEphemeral(ephemeral).queue();
    }

    @NotNull
    public String getAuthorId() {
        return event.getUser().getId();
    }

    public UserConfig getUserConfig() {
        return UsersUtils.findUserByID(event.getUser().getId());
    }

    public UserStorage getUserStorage() {
        return DBUtils.findStorageById(getAuthorId());
    }

    public void respond(Object o) {
        respond(o.toString());
    }

    public void respondE(String message) {
        respond(message, true, null, null);
    }

    public OptionMapping getOptions(String s) {
        if (event.getOption(s) == null) {
            return null;
        }
        return event.getOption(s);
    }

    public List<OptionMapping> getAllOptions(){
        return event.getOptions();
    }

    public Optional<RichCustomEmoji> getEmoji(String name) {
        if (isFromGuild() && getGuild() != null) {
            return event.getGuild().getEmojisByName(name, true).stream().findFirst();
        }
        return Optional.empty();
    }


    public GuildConfig getGuildConfig() {
        return GuildsUtils.findGuildByID(event.getGuild().getId());
    }

    public void respond(String message, Button button) {
        event.reply(message).addComponents(ActionRow.of(button)).queue();
    }

    public void respondModal(Modal modal) {
        respondModal(modal, null);
    }

    public void respondModal(Modal modal, Consumer<Void> action) {
        event.replyModal(modal).queue(action);
    }

    public void updateGuildConfig(GuildConfig guildConfig) {
        GuildsUtils.updateGuildByConfigObject(guildConfig);
    }
}
