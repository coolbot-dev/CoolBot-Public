package dev.coolbot.bot.managers.guild.features;

import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.interactions.commands.OptionType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class FeatureOption {
    public OptionType type;
    public ChannelType channelType;
    public String name;
    public String description;

    private final int min;
    private final int max;
    private List<String> values;
    private boolean allowMultiple;
    private boolean optional;

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, int min, int max, String description) {
        this(type, channelType, name, value, min, max, description, false, false);
    }

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, String description) {
        this(type, channelType, name, value, description, false, false);
    }

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, int min, int max, String description, boolean allowMultiple) {
        this(type, channelType, name, value, min, max, description, allowMultiple, false);
    }

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, int min, int max, String description, boolean allowMultiple, boolean optional) {
        this.type = type;
        this.channelType = channelType;
        this.name = name;
        this.min = min;
        this.max = max;
        this.description = description;
        this.allowMultiple = allowMultiple;
        this.optional = optional;
        this.values = new ArrayList<>();
        
        // Set initial value if provided; skip default placeholder for optional options so they start empty
        if (value != null && !value.isEmpty() && !(optional && "DEFAULT_VALUE".equals(value))) {
            this.values.add(value);
        }
    }

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, String description, boolean allowMultiple) {
        this(type, channelType, name, value, description, allowMultiple, false);
    }

    public FeatureOption(OptionType type, ChannelType channelType, String name, String value, String description, boolean allowMultiple, boolean optional) {
        this.type = type;
        this.channelType = channelType;
        this.name = name;
        this.min = 0;
        this.max = 0;
        this.description = description;
        this.allowMultiple = allowMultiple;
        this.optional = optional;
        this.values = new ArrayList<>();
        
        // Set initial value if provided; skip default placeholder for optional options so they start empty
        if (value != null && !value.isEmpty() && !(optional && "DEFAULT_VALUE".equals(value))) {
            this.values.add(value);
        }
    }

    public static FeatureOption role() {
        return new FeatureOption(OptionType.ROLE, null, "role", "DEFAULT_VALUE", "The role for this feature");
    }

    public static FeatureOption role(boolean allowMultiple) {
        return new FeatureOption(OptionType.ROLE, null, "role", "DEFAULT_VALUE", "The role for this feature", allowMultiple);
    }

    public static FeatureOption textChannel() {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.TEXT, "channel", "DEFAULT_VALUE", "The text channel for this feature");
    }

    public static FeatureOption textChannel(boolean allowMultiple) {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.TEXT, "channel", "DEFAULT_VALUE", "The text channel for this feature", allowMultiple);
    }

    public static FeatureOption voiceChannel() {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.VOICE, "voice_channel", "DEFAULT_VALUE", "The voice channel for this feature");
    }

    public static FeatureOption voiceChannel(boolean allowMultiple) {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.VOICE, "voice_channel", "DEFAULT_VALUE", "The voice channel for this feature", allowMultiple);
    }

    public static FeatureOption category() {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.CATEGORY, "category", "DEFAULT_VALUE", "The category for this feature");
    }

    public static FeatureOption category(boolean allowMultiple) {
        return new FeatureOption(OptionType.CHANNEL, ChannelType.CATEGORY, "category", "DEFAULT_VALUE", "The category for this feature", allowMultiple);
    }
    public static FeatureOption string(boolean allowMultiple) {
        return new FeatureOption(OptionType.STRING, null, "string", "DEFAULT_VALUE", "The string for this feature", allowMultiple);
    }

    public boolean asBoolean() {
        return Boolean.parseBoolean(getValue());
    }

    /** Definitions belong to the enum; mutable values belong to one guild. */
    public FeatureOption copy() {
        FeatureOption copy = new FeatureOption(type, channelType, name, null, min, max, description, allowMultiple, optional);
        copy.values = new ArrayList<>(getValues());
        return copy;
    }

    public String getName() {
        return capitalizeString(name);
    }

    public String getValue() {
        // Return first value from values list, or null if empty
        if (values != null && !values.isEmpty()) {
            return values.get(0);
        }
        return null;
    }

    public List<String> getValues() {
        if (values == null) {
            values = new ArrayList<>();
        }
        return new ArrayList<>(values);
    }

    public void setValue(String... vals) {
        if (vals == null || vals.length == 0) {
            this.values = new ArrayList<>();
            return;
        }
        
        this.values = new ArrayList<>();
        
        if (allowMultiple) {
            // Add all values
            for (String val : vals) {
                if (val != null && !val.isEmpty()) {
                    this.values.add(val);
                }
            }
        } else {
            // Only keep first value
            if (vals[0] != null && !vals[0].isEmpty()) {
                this.values.add(vals[0]);
            }
        }
    }

    public boolean addValue(String val) {
        if (!allowMultiple || val == null || val.isEmpty()) {
            return false;
        }
        
        if (values == null) {
            values = new ArrayList<>();
        }
        
        if (!values.contains(val)) {
            values.add(val);
            return true;
        }
        return false;
    }

    public boolean removeValue(String val) {
        if (values == null) {
            return false;
        }
        return values.remove(val);
    }

    public boolean hasMultipleValues() {
        return values != null && values.size() > 1;
    }

    public boolean isAllowMultiple() {
        return allowMultiple;
    }

    public int getValueAsInt() {
        String val = getValue();
        if (val == null) {
            return 0;
        }
        return Integer.parseInt(val);
    }

    public boolean isMentionable() {
        return type.equals(OptionType.CHANNEL) || type.equals(OptionType.ROLE) || type.equals(OptionType.MENTIONABLE);
    }

    public int getMin() {
        return min;
    }

    public int getMax() {
        return max;
    }

    public FeatureOption withName(String name) {
        this.name = name;
        return this;
    }

    public FeatureOption withDescription(String description){
        this.description = description;
        return this;
    }

    public FeatureOption withAllowMultiple(boolean allowMultiple) {
        this.allowMultiple = allowMultiple;
        return this;
    }

    public FeatureOption withOptional(boolean optional) {
        this.optional = optional;
        return this;
    }

    public boolean isOptional() {
        return optional;
    }

    public void setOptional(boolean optional) {
        this.optional = optional;
    }

    public String getDescription() {
        return description;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof FeatureOption that)) return false;
        return type == that.type && Objects.equals(name, that.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, name);
    }
}
