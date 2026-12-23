package dev.coolbot.bot.managers.guild.features;

import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.interactions.commands.OptionType;

import java.util.HashSet;
import java.util.Set;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class GuildFeature {
    public GuildFeatureType type;
    public boolean enabled;
    private Set<FeatureOption> options;

    public GuildFeature(String name, Set<FeatureOption> options) {
        this.type = GuildFeatureType.valueOf(name.toUpperCase());
        this.options = options;
        this.enabled = false;
    }

    public GuildFeature(String name) {
        new GuildFeature(name, new HashSet<>());
    }

    public FeatureOption getOption(String name) {
        return getOptions().stream().filter(option -> option.getName().equalsIgnoreCase(name)).findFirst().orElse(new FeatureOption(OptionType.UNKNOWN, ChannelType.UNKNOWN, "unknown", "unknown", "unknown"));

    }



    public GuildFeatureType getType() {
        return type;
    }

    public Set<FeatureOption> getOptions() {
        if (options == null) {
            options = new HashSet<>();
        }
        return options;
    }

    public void setOptions(Set<FeatureOption> options) {
        this.options = options;
    }

    public void setOption(FeatureOption option) {
        if (options == null) {
            options = new HashSet<>();
        }
        this.options.remove(option);
        this.options.add(option);

    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getName() {

        return capitalizeString(type.getName());
    }

}
