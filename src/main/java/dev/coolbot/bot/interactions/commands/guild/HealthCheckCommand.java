package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.VCManagerRouteSupport;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

public class HealthCheckCommand extends CommandBase {

    private static final String error = ":octagonal_sign: ";
    private static final String warn = ":warning: ";
    private final static String check = ":white_check_mark: ";

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Guild guild = ctx.getGuild();
        GuildConfig guildConfig = ctx.getGuildConfig();
        StringBuilder messageBuilder = new StringBuilder();
        StringBuilder fixBuilder = new StringBuilder();

        messageBuilder.append("## HealthCheck results for ").append(guild.getName()).append("\n");
        fixBuilder.append("Any features with null values will be disabled and listed below:\n");


        boolean checkOnly = ctx.getOptions("action").getAsString().equals("check");

        for (GuildFeatureType featureType : GuildFeatureType.values()) {
            GuildFeature feature = guildConfig.getFeature(featureType);
            messageBuilder.append("Feature: **").append(feature.getName()).append("**\n");
            messageBuilder.append("    ").append(feature.isEnabled() ? check + "**Enabled**" : warn + "**Disabled**").append("\n");
            for (FeatureOption option : feature.getOptions()) {
                messageBuilder.append("    ");
                boolean usingVCManRoutes = featureType == GuildFeatureType.VCMAN
                    && ("category".equals(option.name) || "voice_channel".equals(option.name))
                    && VCManagerRouteSupport.hasConfiguredRoutes(guildConfig);
                if (usingVCManRoutes) {
                    messageBuilder.append(check).append(option.getName()).append(" is covered by configured VC Manager routes\n");
                    continue;
                }
                List<String> values = new ArrayList<>(option.getValues());

                if (values.isEmpty()) {
                    if (option.isOptional()) {
                        messageBuilder.append(check).append(option.getName()).append(" is not set (optional)\n");
                        continue;
                    }
                    messageBuilder.append(warn).append(option.getName()).append(" is not set!\n");
                    continue;
                }
                for (String currentValue : values) {
                    if (option.type.equals(OptionType.CHANNEL)) {
                        if (option.channelType.equals(ChannelType.TEXT)) {
                            TextChannel channel = guild.getTextChannelById(currentValue);
                            if (channel == null) {
                                messageBuilder.append(error).append(option.getName()).append(" no longer exists! (value=").append(currentValue).append(")\n");
                                if (!checkOnly) {
                                    feature.enabled = false;
                                }
                            } else {
                                messageBuilder.append(check).append(option.getName()).append(" is set to ").append(channel.getAsMention()).append("\n");
                            }
                        }
                        if (option.channelType.equals(ChannelType.VOICE)) {
                            VoiceChannel channel = guild.getVoiceChannelById(currentValue);
                            if (channel == null) {
                                messageBuilder.append(error).append(option.getName()).append(" no longer exists! (value=").append(currentValue).append(")\n");
                                if (!checkOnly) {
                                    feature.enabled = false;
                                }
                            } else {
                                messageBuilder.append(check).append(option.getName()).append(" is set to ").append(channel.getAsMention()).append("\n");
                            }
                        }
                        if (option.channelType.equals(ChannelType.CATEGORY)) {
                            Category channel = guild.getCategoryById(currentValue);
                            if (channel == null) {
                                messageBuilder.append(error).append(option.getName()).append(" no longer exists! (value=").append(currentValue).append(")\n");
                                if (!checkOnly) {
                                    feature.enabled = false;
                                }

                            } else {
                                messageBuilder.append(check).append(option.getName()).append(" is set to ").append(channel.getName()).append("\n");
                            }
                        }
                    }
                    if (option.type.equals(OptionType.ROLE)) {
                        Role role = guild.getRoleById(currentValue);
                        if (role == null) {
                            messageBuilder.append(error).append(option.getName()).append(" no longer exists! (value=").append(currentValue).append(")\n");
                            if (!checkOnly) {
                                feature.enabled = false;
                            }
                        } else {
                            messageBuilder.append(check).append(option.getName()).append(" is set to ").append(role.getAsMention()).append("\n");
                        }
                    }
                    if (option.type.equals(OptionType.INTEGER)) {
                        int value = option.getValueAsInt();
                        if (value > option.getMax()) {
                            messageBuilder.append(error).append(option.getName()).append(" is set too high! (value=").append(currentValue).append(", max=").append(option.getMax()).append(")\n");
                        } else if (value < option.getMin()) {
                            messageBuilder.append(error).append(option.getName()).append(" is set too low! (value=").append(currentValue).append(", min=").append(option.getMin()).append(")\n");
                        } else {
                            messageBuilder.append(check).append(option.getName()).append(" is set to ").append(value).append("\n");
                        }
                    }
                }
            }
            if (!checkOnly) {
                if (feature.enabled != guildConfig.getFeature(feature.type).enabled) {
                    fixBuilder.append(" -").append(feature.getName()).append(" is now disabled");
                }
                guildConfig.updateFeature(feature);
            }
        }


        if (!checkOnly) {
            guildConfig.updateSelf();
            if (fixBuilder.toString().equals("Any features with null values will be disabled and listed below:\n")) {
                ctx.respondE("No action was taken");
            }
            ctx.respondE(fixBuilder.toString());
        } else {
            ctx.respond(messageBuilder.toString());
        }
    }

    @Override
    public String getName() {
        return "guild healthcheck";
    }

    @Override
    public String getHelp() {
        return "Checks and optionally disables all incomplete guild features.";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "action", "The action to take, check or fix (disable incomplete)", true)
                .addChoice("check", "check")
                .addChoice("fix", "fix"));
    }
}
