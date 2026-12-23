package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.ModalInteractionContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.utils.FileUpload;
import org.jetbrains.annotations.NotNull;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import java.awt.*;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.util.Arrays;

import static dev.coolbot.bot.utils.Log.info;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class OldModalListener extends CBGenericListener {

    /**
     * Handles the modal interaction event. It processes different modal interactions based on their IDs and performs specific actions.
     *
     * @param event the ModalInteractionEvent representing the interaction event
     */
    @Override
    public void onModalInteraction(@NotNull ModalInteractionEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        // Note: InteractionsListener also handles modals, but this is a fallback
        if (!Bot.isReady) {
            return;
        }
        
        try {
            ModalInteractionContext ctx = new ModalInteractionContext(event);
            String authorId = ctx.getAuthorId();
            if (ctx.idEquals("tag_create")) {
                String name = ctx.getValue("tag_create_name");
                String title = ctx.getValue("tag_create_title");
                String content = ctx.getValue("tag_create_content");
                GuildConfig guildConfig = ctx.getGuildConfig();
                if (guildConfig.tagMap.get(name) != null) {
                    ctx.reply("A tag with that name already exists!", true);
                } else {
                    guildConfig.tagMap.put(name, new Tag(authorId, name, title, content));
                    ctx.reply("Adding new tag `" + name + "` with content: ```" + content + "```");
                }
                ctx.updateGuildConfig(guildConfig);
                return;
            }
            if (ctx.idEquals("tag_edit")) {
                String name = Bot.tagEditing.get(authorId);
                String title = ctx.getValue("tag_edit_title");
                String content = ctx.getValue("tag_edit_content");
                GuildConfig guildConfig = ctx.getGuildConfig();
                Tag tag = guildConfig.tagMap.get(name);
                tag.content = content;
                tag.title = title;

                guildConfig.tagMap.put(name, tag);
                ctx.updateGuildConfig(guildConfig);
                ctx.reply("Edited tag `" + name + "`!");
                Bot.tagEditing.remove(authorId);
            }

            if (ctx.idEquals("javascript_eval")) {
                if (!dev.coolbot.bot.api.v1.Authz.isOwnerUser(authorId)) {
                    ctx.reply("Bot owner required.", true);
                    return;
                }
                info("STARTING EVAL");
                TextChannel channel = ctx.getGuild().getTextChannelById(ctx.getParam(1));
                ScriptEngine se = new ScriptEngineManager().getEngineByName("rhino");
                se.put("channel", channel);
                se.put("eb", EmbedUtils.getBuilder());
                se.put("guild", ctx.getGuild());
                se.put("member", ctx.getMember());
                se.put("ctx", ctx);
                se.put("LoggingUtils", System.out);


                StringBuilder evalString = new StringBuilder();
                evalString.append(ctx.getValue("code"));

                evalString = new StringBuilder(evalString.toString().trim());
                evalString = new StringBuilder(evalString.toString().replaceAll("```|js", ""));
                try {
                    Object eval = se.eval(evalString.toString());
                    Log.info(eval);
                    EmbedBuilder eb = EmbedUtils.getBuilder()
                            .setTitle("Evaluated Successfully!")
                            .setDescription((CharSequence) eval)
                            .setColor(Color.GREEN);
                    channel.sendMessageEmbeds(eb.build()).queue();
                } catch (Exception e) {
                    File errorFile = new File(Bot.config.getDirectory() + Bot.fileSep + "eval-error.log");
                    PrintWriter writer = null;
                    try {
                        writer = new PrintWriter(errorFile);
                    } catch (FileNotFoundException ex) {
                        logStackTrace(ex);
                    }
                    String errorString;
                    errorString = Arrays.toString(e.getStackTrace());
                    errorString = errorString.substring(1);
                    errorString = errorString.substring(0, errorString.length() - 1);
                    errorString = errorString.replaceAll(",", "\n");
                    writer.write("Exception while attempting to evaluate:\n====================== CODE START ======================\n");
                    writer.write(evalString.toString());
                    writer.write("\n====================== CODE END ======================\n");
                    writer.write(e + "\n");
                    writer.write(errorString);
                    writer.close();

                    channel.sendFiles(FileUpload.fromData(errorFile)).queue();
                }

            }

        } catch (Exception e) {
            logStackTrace(e);
        }
    }
}
