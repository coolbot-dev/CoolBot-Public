package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.modals.Modal;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.GeneralUtils.getJumpLinkFromMessage;

public class QuoteCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildConfig guildConfig = ctx.getGuildConfig();
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.QUOTE);
        if (!feature.enabled) {
            ctx.respond("Quotes are not enabled in this guild!");
            return;
        }

        Member member = ctx.getOptions("user").getAsMember();
        Modal.Builder builder = Modal.create("quote_create", "Quoting " + member.getEffectiveName());
        builder.addComponents(Label.of("Quote", TextInput.create("quote_text",  TextInputStyle.PARAGRAPH)
                .setMinLength(2)
                .setMaxLength(1500)
                .setRequired(true)
                .build()));

        ctx.getEvent().replyModal(builder.build()).queue(hook -> {
            Bot.waiter.waitForEvent(
                    ModalInteractionEvent.class,
                    p -> p.getModalId().equals("quote_create"),
                    e -> {
                        String content = e.getValue("quote_text").getAsString();
                        String descriptionBuilder = content;
                        String embedTitle = member.getEffectiveName() + " allegedly said ";

                        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
                        embedBuilder.setTitle(embedTitle);
                        embedBuilder.setDescription(descriptionBuilder.trim());
                        embedBuilder.setTimestamp(ZonedDateTime.now());
                        embedBuilder.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                        embedBuilder.setFooter("Quoted by: " + ctx.getMember().getEffectiveName() + ", ");
                        embedBuilder.setColor(651652789);

                        Guild guild = ctx.getGuild();
                        String channelId = feature.getOption("channel").getValue();
                        TextChannel channel = guild.getTextChannelById(channelId);
                        if (channel == null) {
                            ctx.respond("Could not find that channel, ask your server staff to check the config!");
                        }
                        channel.sendMessageEmbeds(embedBuilder.build()).queue(m -> e.reply("Complete! " + getJumpLinkFromMessage(m)).setEphemeral(true).queue());
                    },
                    5L, TimeUnit.MINUTES,
                    () -> {
                        ctx.respondE("Timed out waiting for modal input!");
                    }

            );
        });


    }

    @Override
    public String getName() {
        return "quote";
    }

    @Override
    public String getHelp() {
        return "Quote a user saying something!\nUsage: /quote user:@user";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to quote", true));
    }
}
