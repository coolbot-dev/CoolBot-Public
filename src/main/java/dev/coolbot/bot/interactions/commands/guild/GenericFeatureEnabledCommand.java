package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.MessageTopLevelComponent;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class GenericFeatureEnabledCommand extends CommandBase {
    private final GuildFeatureType type;
    String name;

    public GenericFeatureEnabledCommand(GuildFeatureType type) {
        this.type = type;
        this.name = type.toString().toLowerCase();
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        boolean enabled;
        GuildConfig guildConfig = ctx.getGuildConfig();

        GuildFeature feature = guildConfig.getFeature(type);
        enabled = feature.enabled;
        String msg = getMsg(feature);

        String interactionId = UUID.randomUUID().toString().substring(0, 6);


        ctx.respond(msg, true, (e) -> {
            Bot.waiter.waitForEvent(ButtonInteractionEvent.class,
                    predicate -> predicate.getUser().getId().equals(ctx.getAuthorId()) && predicate.getButton().getCustomId().endsWith(interactionId),
                    event -> {
                        ButtonInteractionContext btx = new ButtonInteractionContext(event);
                        if (!btx.getMember().hasPermission(Permission.MANAGE_SERVER)) {
                            btx.respond("You are not allowed to use this button!");
                            return;
                        }
                        if (btx.getId().startsWith("enable_" + name + "_false")) {
                            feature.enabled = false;
                            guildConfig.updateFeature(feature);
                            Consumer<Guild> onDisable = feature.getType().getOnDisable();
                            if (onDisable != null) {
                                onDisable.accept(ctx.getGuild());
                            }


                        } else if (btx.getId().startsWith("enable_" + name + "_true")) {
                            feature.enabled = true;
                            guildConfig.updateFeature(feature);
                            Consumer<Guild> onEnable = feature.getType().getOnEnable();
                            if (onEnable != null) {
                                onEnable.accept(ctx.getGuild());
                            }


                        }
                        try{
                            event.getInteraction().editButton(event.getButton().asDisabled()).queue();
                            event.getMessage().editMessage(getMsg(feature)).queue();
                        } catch (Exception ignored){

                        }

                    }, 1L, TimeUnit.MINUTES,
                    () -> {
                        e.retrieveOriginal().queue(original -> {
                            List<Button> newBtns = new ArrayList<>();
                            for (MessageTopLevelComponent button : original.getComponents()) {
                                Button btn = (Button) button;
                                newBtns.add(btn.asDisabled());
                            }
                            original.editMessage(getMsg(feature)).setComponents(ActionRow.of(newBtns)).queue();
                        });
                    });
        }, List.of(new ButtonImpl("enable_" + name + "_true:" + interactionId, "Enable", ButtonStyle.SUCCESS, enabled, null),
                new ButtonImpl("enable_" + name + "_false:" + interactionId, "Disable", ButtonStyle.DANGER, !enabled, null)));


        guildConfig.updateFeature(feature);
    }

    @Override
    public String getName() {
        return "feature " + name + " enabled";
    }

    @Override
    public String getHelp() {
        return "Enable or disable " + name + " \nUsage: /guild " + name + " enabled:boolean";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public boolean isShowInHelp() {
        return false;
    }

    private String getMsg(GuildFeature feature) {
        String msg = capitalizeString(name) + " is currently: `" + (feature.enabled ? "enabled" : "disabled")
                + "`, default value is: `" + (new GuildFeature(feature.type.name()).enabled ? "enabled" : "disabled") + "`";
        return msg;
    }
}
