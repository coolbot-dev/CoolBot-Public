package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class TagTransferCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String name = ctx.getOptions("name").getAsString();
        Member user = ctx.getOptions("user").getAsMember();
        GuildConfig guildConfig = ctx.getGuildConfig();
        Tag tag = guildConfig.tagMap.get(name);


        if (tag != null) {
            if (tag.ownerID.equals(ctx.getAuthorId())) {
                ctx.respond("Transferring ownership of tag`" + tag.name + "` to " + user.getAsMention());
                tag.ownerID = user.getId();
            } else {
                if (ctx.getMember().hasPermission(Permission.MANAGE_SERVER)) {
                    String buttonID = UUID.randomUUID().toString().substring(0, 10);
                    ctx.getEvent().reply("You do not own this tag, but you have permission to force a transfer")
                            .setComponents(ActionRow.of(new ButtonImpl(buttonID, "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\u2705"))))
                            .queue((hook -> {
                                Bot.waiter.waitForEvent(
                                        ButtonInteractionEvent.class,
                                        (e) -> e.getMember().getId().equals(ctx.getAuthorId()) && e.getButton().getCustomId().equals(buttonID),
                                        (e) -> {
                                            Message message = hook.retrieveOriginal().complete();
                                            message.editMessage("Force transfer successful!").setComponents(List.of()).queue();
                                            tag.ownerID = user.getId();
                                        },
                                        1L, TimeUnit.MINUTES,
                                        () -> {
                                            Message message = hook.retrieveOriginal().complete();
                                            message.editMessage("Force transfer timed out!").setComponents(List.of()).queue();
                                        }
                                );
                            }));
                } else {
                    ctx.respondE("You do not have permission to force transfer this tag, and you do not own it!");
                    return;
                }

            }
            guildConfig.tagMap.put(tag.name, tag);
            ctx.updateGuildConfig(guildConfig);
        } else {
            ctx.respondE("Tag does not exist!");
        }
    }

    @Override
    public String getName() {
        return "tag transfer";
    }

    @Override
    public String getHelp() {
        return "Transfers a tag to another owner\nUsage: /tag transfer name:name user:@user";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "The tag to transfer", true)
                        .setAutoComplete(true),
                new OptionData(OptionType.USER, "user", "The user to transfer the tag to", true));
    }

    @Override
    public String category() {
        return "Tag";
    }
}
