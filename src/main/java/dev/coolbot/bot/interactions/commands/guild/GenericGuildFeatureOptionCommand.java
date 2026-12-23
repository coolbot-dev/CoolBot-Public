package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.IMentionable;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class GenericGuildFeatureOptionCommand extends CommandBase {


    GuildFeatureType type;
    String name;
    FeatureOption option;

    public GenericGuildFeatureOptionCommand(GuildFeatureType type, FeatureOption option) {
        this.type = type;
        this.name = type.toString().toLowerCase();
        this.option = option;
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildConfig guildConfig = ctx.getGuildConfig();
        GuildFeature feature = guildConfig.getFeature(type);
        FeatureOption option = feature.getOption(this.option.name).copy();
        
        if (option.isMentionable()) {
            OptionMapping optionMapping = ctx.getOptions(option.name);
            if (optionMapping == null) {
                String responseString = formatValuesForDisplay(ctx, option);
                ctx.respondE(capitalizeString(name) + " " + option.getName().toLowerCase() + " is " + responseString);
                return;
            }
            IMentionable object = optionMapping.getAsMentionable();
            
            String objectId = object.getId();
            
            // Handle toggle behavior for multi-value options
            if (option.isAllowMultiple()) {
                List<String> currentValues = option.getValues();
                if (currentValues.contains(objectId)) {
                    // Value exists, remove it
                    option.removeValue(objectId);
                    ctx.respondE("Removed " + object.getAsMention() + " from " + capitalizeString(name) + " " + option.getName().toLowerCase());
                } else {
                    // Value doesn't exist, add it
                    option.addValue(objectId);
                    ctx.respondE("Added " + object.getAsMention() + " to " + capitalizeString(name) + " " + option.getName().toLowerCase());
                }
            } else {
                // Single value behavior
                option.setValue(objectId);
                ctx.respondE(capitalizeString(name) + " " + option.getName().toLowerCase() + " is now " + object.getAsMention());
            }

            feature.setOption(option);
            guildConfig.updateFeature(feature);
        } else {
            String value = null;
            OptionMapping optionMapping = ctx.getOptions(option.name);
            if (optionMapping == null) {
                String currentValue = option.getValue();
                ctx.respondE(capitalizeString(name) + " " + option.getName().toLowerCase() + " is " + (currentValue != null ? currentValue : "not set"));
                return;
            }

            if (option.type.equals(OptionType.INTEGER)) {
                value = String.valueOf(optionMapping.getAsInt());
            } else if (option.type.equals(OptionType.BOOLEAN)) {
                value = String.valueOf(optionMapping.getAsBoolean());
            }

            // Handle toggle behavior for multi-value options
            if (option.isAllowMultiple()) {
                List<String> currentValues = option.getValues();
                if (currentValues.contains(value)) {
                    // Value exists, remove it
                    option.removeValue(value);
                    ctx.respondE("Removed " + value + " from " + capitalizeString(name) + " " + option.getName().toLowerCase());
                } else {
                    // Value doesn't exist, add it
                    option.addValue(value);
                    ctx.respondE("Added " + value + " to " + capitalizeString(name) + " " + option.getName().toLowerCase());
                }
            } else {
                // Single value behavior
                option.setValue(value);
                ctx.respondE(capitalizeString(name) + " " + option.getName().toLowerCase() + " is now " + value);
            }

            feature.setOption(option);
            guildConfig.updateFeature(feature);
        }
    }

    @Override
    public String getName() {
        return "feature " + name + " " + option.name;
    }

    @Override
    public String getHelp() {
        return "Set the " + option.type.toString().toLowerCase() + " for " + name + " \nUsage: /guild " + name + " " + option.name + ":" + option.type.toString().toLowerCase();
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public boolean isShowInHelp() {
        return false;
    }

    @Override
    public List<OptionData> getOptions() {
        OptionData optionData = new OptionData(option.type, option.name,
                "The " + option.type.toString().toLowerCase() + " to use", false);
        if (option.channelType != null) {
            optionData = optionData.setChannelTypes(option.channelType);
        }
        if (option.type.equals(OptionType.INTEGER)) {
            optionData.setMinValue(option.getMin()).setMaxValue(option.getMax());
        }
        return List.of(optionData);
    }

    /**
     * Formats the values of a FeatureOption for display, handling both single and multiple values.
     * For mentionable types, attempts to convert IDs to mentions.
     */
    private String formatValuesForDisplay(SlashCommandContext ctx, FeatureOption option) {
        List<String> values = option.getValues();
        if (values == null || values.isEmpty()) {
            return "not set";
        }

        if (option.hasMultipleValues()) {
            // Multiple values - format as a list
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    result.append(", ");
                }
                result.append(formatSingleValue(ctx, option, values.get(i)));
            }
            return result.toString();
        } else {
            // Single value
            return formatSingleValue(ctx, option, values.get(0));
        }
    }

    /**
     * Formats a single value for display, converting IDs to mentions for mentionable types.
     */
    private String formatSingleValue(SlashCommandContext ctx, FeatureOption option, String value) {
        if (option.isMentionable()) {
            Guild guild = ctx.getGuild();
            if (guild != null) {
                IMentionable mentionable = guild.getRoleById(value);
                if (mentionable == null) mentionable = guild.getVoiceChannelById(value);
                if (mentionable == null) mentionable = guild.getTextChannelById(value);
                if (mentionable == null) mentionable = guild.getCategoryById(value);
                if (mentionable != null) {
                    return mentionable.getAsMention();
                }
            }
        }
        return value;
    }
}
