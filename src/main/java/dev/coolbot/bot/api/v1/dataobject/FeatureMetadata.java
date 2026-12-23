package dev.coolbot.bot.api.v1.dataobject;

import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.FeatureStatus;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FeatureMetadata {
    private List<String> tags;
    private String name;
    private String description;
    private List<OptionMetadata> options;
    /** One of: ACTIVE, DEPRECATED, DISABLED. Omitted when ACTIVE for backward compatibility. */
    private String status;
    /** Shown in dashboard when feature is deprecated or disabled. */
    private String statusMessage;

    public FeatureMetadata(GuildFeatureType gft){
        this.tags = gft.getTags();
        this.name = gft.getName();
        this.description = gft.getDescription();
        this.options = new ArrayList<>();
        for (FeatureOption option : gft.options()) {
            options.add(new OptionMetadata(option));
        }
        FeatureStatus fs = gft.getFeatureStatus();
        this.status = fs != null ? fs.name() : null;
        this.statusMessage = gft.getFeatureStatusMessage();
        if ("ACTIVE".equals(this.status)) {
            this.status = null;
            this.statusMessage = null;
        }
    }


    public static class OptionMetadata{
        private String name;
        private String description;
        private boolean isMultiple;
        private boolean isOptional;
        private int min;
        private int max;

        public OptionMetadata(FeatureOption opt){
            this.name = opt.getName().toUpperCase(Locale.ROOT);
            this.description = opt.getDescription();
            this.isMultiple = opt.isAllowMultiple();
            this.isOptional = opt.isOptional();
            this.min = opt.getMin();
            this.max = opt.getMax();

        }

    }


}
