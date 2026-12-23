package dev.coolbot.bot.interactions.commands.general;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.guild.GenericFeatureEnabledCommand;
import dev.coolbot.bot.interactions.commands.guild.GenericGuildFeatureOptionCommand;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.HybridCommandHandler;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.awt.*;
import java.util.List;

import static dev.coolbot.bot.utils.EmbedUtils.getBPbuilder;

public class HelpSlashCommand extends CommandBase {

    HybridCommandHandler handler;

    public HelpSlashCommand(HybridCommandHandler handler) {
        this.handler = handler;
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        MessageChannelUnion channel = ctx.getChannel();
        SlashCommandInteractionEvent event = ctx.getEvent();

        boolean isFromGuild = ctx.isFromGuild();
        if(isFromGuild){
            GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        }

        OptionMapping commandOption = ctx.getOptions("command");
        String search = commandOption != null ? commandOption.getAsString() : null;

        if (search == null) {
            ctx.respondE("View all commands at " + dev.coolbot.bot.utils.DashboardUrls.commands());
            return;
        }
        CommandBase cmd = handler.getCommand(search, event.getGuild());

        if (cmd == null) {
            event.reply("No commands found for `" + search + "`").setEphemeral(true).queue();
            return;
        }

        EmbedBuilder builder = EmbedUtils.getBuilder();
        builder.setTitle("/" + cmd.getName());
        builder.addField("Command Description:", cmd.getHelp().replaceAll("!", "/"), false);
        builder.addField("Package", cmd.getPackage(), false);
        builder.setColor(Color.green);
        event.replyEmbeds(builder.build())
                .addComponents(ActionRow.of(new ButtonImpl("embed_del:" + ctx.getAuthorId(), "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\uD83D\uDDD1"))))
                .queue();
    }


    @Override
    public String getName() {
        return "help";
    }

    @Override
    public String getHelp() {
        return "Help, but for slash commands\nUsage: /help";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "command", "The specific command to search for", false).setAutoComplete(true));
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }
}
