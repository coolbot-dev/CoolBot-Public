package dev.coolbot.bot.managers.guild.features;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.utils.fortnite.FNShop;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public enum GuildFeatureType {
    LOG(List.of("Management", "Utility"), "Guild event and error logging",
            List.of(FeatureOption.textChannel(),
                    new FeatureOption(OptionType.BOOLEAN, null, "errors_only", "false", "Only show stack traces, not other events"))),
    STARBOARD(List.of("Fun"), "Allow users to highlight the best messages in the server",
            List.of(FeatureOption.textChannel().withDescription("The board channel where messages are posted"),
                    new FeatureOption(OptionType.INTEGER, null, "threshold", "1", 1, 10, "The amount of stars required before a message is posted to the board"))),
    SPOTIFY(List.of("Fun"), "Track, publish, and compare what members are listening to on Spotify",
            List.of(FeatureOption.textChannel().withDescription("The channel to publish to"))),
    COUNTING(List.of("Fun"), "A channel for users to count, that's it.",
            List.of(FeatureOption.textChannel().withDescription("The counting channel"))),
    VCMAN(List.of("Utility"), "Automatic creation and destruction of Voice Channels using a join to create channel",
            List.of(FeatureOption.category().withDescription("The category where channels will be managed"),
                    FeatureOption.voiceChannel().withDescription("The join to create channel"),
                    FeatureOption.role(true).withName("manager_role").withDescription("Members with these roles can run all VC Manager commands and bypass owner-only and lock/reject restrictions").withOptional(true),
                    new FeatureOption(OptionType.BOOLEAN, null, "allow_user_targeted_actions", "true", "Whether user-targeted VC commands (/vc permit and /vc reject) are enabled"),
                    new FeatureOption(OptionType.BOOLEAN, null, "logging", "false", "Wether to log channel creation and deleted performed by VC Mangere")), "VC Manager"),
    TROLLCOMMANDS(List.of("Fun"), "Spam pings, spam DMs, move members between voice channels", List.of(), "Troll Commands"),
    AUTOROLE(List.of("Management", "Utility"), "Automatically assign a role on server join",
            List.of(FeatureOption.role().withDescription("The role to assign"))),
    QUOTE(List.of("Fun"), "Quote users saying things and post them to a channel",
            List.of(FeatureOption.textChannel().withDescription("The channel where quotes will be posted"))),
    VOICELOGGING(List.of("Management", "Utility"), "Log voice channel joins and leaves",
            List.of(FeatureOption.textChannel().withDescription("The channel where log messages will be posted")), "Voice Logging"),
    FORTNITE(List.of("Fun", "Game", "Fortnite"), "Track everything currently availble in the Fortnite store" ,
            List.of(FeatureOption.textChannel().withDescription("The channel where store listings will be posted"),
                    FeatureOption.role().withDescription("The role that will be pinged when the shop refreshes")),
            "Fortnite", guild -> {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        GuildFeature fortnite = guildConfig.getFeature("FORTNITE");
        TextChannel channel = guild.getTextChannelById(fortnite.getOption("channel").getValue());
        if (channel != null) {
            FNShop shop = FNUtils.getShop();
            List<MessageEmbed> embeds = new ArrayList<>();
            for (FNShop.FNShopItem item : shop.getRoyaleItems("ALL")) {
                embeds.add(item.toEmbed());
                if (embeds.size() == 10) {
                    channel.sendMessageEmbeds(embeds).queue();
                    embeds = new ArrayList<>();
                }
            }
            channel.sendMessageEmbeds(embeds).queue();
            Role role = guild.getRoleById(fortnite.getOption("role").getValue());
            if (role != null) {
                channel.sendMessage(role.getAsMention() + " the shop has updated").queue();
            }
        }

    }, guild -> {

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        GuildFeature feature = guildConfig.getFeature("FORTNITE");
        TextChannel channel = guild.getTextChannelById(feature.getOption("channel").getValue());
        if (channel != null) {
            MessagePaginationAction history = channel.getIterableHistory();
            List<Message> messages = history.stream().filter(message -> message.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())).toList();
            if (!messages.isEmpty()) {
                channel.deleteMessages(messages).queue();
            }
        }

    }),
    WARFRAME(List.of("Fun", "Game"), "Track the Warframe world state, fissures, and market items" , List.of(), "Warframe", guild -> {
        try {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            // Check if category already exists
            Map<String, Object> warframe = guildConfig.getStorage("warframe");
            Object categoryIdObj = warframe.get("category-id");
            if (categoryIdObj != null) {
                Category existingCategory = guild.getCategoryById(categoryIdObj.toString());
                if (existingCategory != null) {
                    // Category already exists, no need to create
                    dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.DEBUG,
                            "Warframe category already exists for guild %s (%s)", guild.getName(), guild.getId());
                    return;
                }
            }
            // Create new category with error handling
            guild.createCategory("Warframe").queue(
                category -> {
                    guildConfig.putStorageItem("warframe", "category-id", category.getId()).updateSelf();
                    dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.INFO,
                            "Created Warframe category for guild %s (%s)", guild.getName(), guild.getId());
                },
                failure -> {
                    dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR,
                            "Failed to create Warframe category for guild %s (%s)", guild.getName(), guild.getId());
                    dev.coolbot.bot.utils.Log.logStackTrace(failure);
                }
            );
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR,
                    "Error in WARFRAME onEnable for guild %s (%s)", guild.getName(), guild.getId());
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }
    }, guild -> {
        try {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            Map<String, Object> warframe = guildConfig.getStorage("warframe");
            if (warframe == null || warframe.isEmpty()) {
                // Already cleaned up
                return;
            }
            Object categoryIdObj = warframe.get("category-id");
            if (categoryIdObj != null) {
                Category category = guild.getCategoryById(categoryIdObj.toString());
                if (category != null) {
                    // Delete all channels first
                    category.getChannels().forEach(channel -> {
                        channel.delete().queue(
                            null,
                            failure -> dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.WARN,
                                    "Failed to delete channel %s in Warframe category for guild %s (%s)",
                                    channel.getName(), guild.getName(), guild.getId())
                        );
                    });
                    // Delete category after a delay to allow channels to be deleted
                    category.delete().queueAfter(3, TimeUnit.SECONDS,
                        success -> dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.DEBUG,
                                "Deleted Warframe category for guild %s (%s)", guild.getName(), guild.getId()),
                        failure -> dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.WARN,
                                "Failed to delete Warframe category for guild %s (%s)", guild.getName(), guild.getId())
                    );
                }
            }
            // Clear storage regardless of whether category was found
            guildConfig.setStorage("warframe", new HashMap<>()).updateSelf();
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR,
                    "Error in WARFRAME onDisable for guild %s (%s)", guild.getName(), guild.getId());
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            // Still try to clear storage even if there was an error
            try {
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                guildConfig.setStorage("warframe", new HashMap<>()).updateSelf();
            } catch (Exception e2) {
                dev.coolbot.bot.utils.Log.logStackTrace(e2);
            }
        }
    }),
    AI(List.of("Fun"), "AI chat and commands via OpenRouter; configure models and prompts at coolbot.dev",
            List.of(
                    new FeatureOption(OptionType.BOOLEAN, null, "embeddings_enabled", "false", "Use channel message context for AI (index selected channels and inject context in chat)"),
                    FeatureOption.textChannel(true).withName("embedding_channels").withDescription("Channels to index for AI context. Only messages from these channels are stored."),
                    FeatureOption.textChannel(true).withName("rag_channels").withDescription("Channels where AI can use message context; if empty, all channels (when context is enabled).").withOptional(true),
                    FeatureOption.textChannel(true).withName("admin_tools_channels").withDescription("Channels where AI can use admin tools (analytics, roster stats). Only these channels get admin tools. Leave empty to disable.").withOptional(true)
            )),
    TICKETS(List.of("Management", "Utility"), "Create and manage support tickets with optional per-category overrides",
            List.of(
                    FeatureOption.role().withName("manager_role").withDescription("Global manager role for tickets when a category-specific override is not set").withOptional(true),
                    FeatureOption.textChannel().withName("transcript_channel").withDescription("Global transcript channel when a category-specific override is not set").withOptional(true)
            ), "Tickets"),
    AUDIO(List.of("Fun", "Utility"), "Music in voice channels", List.of(new FeatureOption(OptionType.INTEGER, null, "volume", "100", 0, 200, "The volume of music"))),
    TAGS(List.of("Management", "Utility"), "Tags for commonly asked questions or solutions" , List.of()),
    POLL(List.of("Fun", "Utility"), "Create and manage polls with templates, multi-choice voting, and export",
            List.of(FeatureOption.role(true).withName("manage_role").withDescription("Users with these roles can manage ALL polls (close, delete)"),
                    FeatureOption.role(true).withName("create_role").withDescription("Users with these roles can create new polls"),
                    FeatureOption.role(true).withName("view_role").withDescription("If set, only users with these, create, or manage roles can view polls").withOptional(true)), "Poll"),
    ROSTER(List.of("Fun", "Game", "Utility", "Star Citizen"), "Create and mange rosters for events",
            List.of(FeatureOption.role().withDescription("The role that appears next to leaders of a group, inherited by rosters on creation but editable for each individual roster"),
                    FeatureOption.role(true).withName("manage_role").withDescription("Users with these roles can manage ALL rosters, not just ones they create"),
                    FeatureOption.role(true).withName("create_role").withDescription("Users with these roles can create new rosters"),
                    FeatureOption.role(true).withName("view_role").withDescription("If this value is present, only users with these, create, or manage roles will be able to view rosters").withOptional(true),
                    FeatureOption.textChannel().withName("default_channel").withDescription("The channel where recurring rosters will be posted."),
                    FeatureOption.category().withName("default_start_category").withDescription("The default category where Roster voice channels will be created (channels inherit the permission of this category)"),
                    FeatureOption.voiceChannel().withName("default_end_channel").withDescription("The default channel users will be moved to when a roster ends"),
                    FeatureOption.string(true).withName("banned_role_name_words").withDescription("These words will be banned from role names.").withOptional(true),
                    FeatureOption.string(true).withName("whitelisted_role_names").withDescription("If set, only these role names are allowed on rosters.").withOptional(true),
                    FeatureOption.string(true).withName("whitelisted_vcgroup_names").withDescription("If set, only these VC group names are allowed on rosters.").withOptional(true),
                    new FeatureOption(OptionType.BOOLEAN, null, "roster_showcase", "false", "Show off events on a public page"),
                    new FeatureOption(OptionType.BOOLEAN, null, "roster_voting_enabled", "false", "Let members vote for which roster and timeslot to run"),
                    new FeatureOption(OptionType.BOOLEAN, null, "remind_organizer_stale_drafts", "false", "DM organizers when a draft roster's scheduled start is in the past (once daily, same schedule as recurring rosters)"),
                    new FeatureOption(OptionType.BOOLEAN, null, "remind_unstarted_at_after_start", "false", "DM the organizer when a linked roster reaches its start time but has not been started, repeating every 2 minutes until started or muted")), "Roster"),
    VOICETIMELINE(List.of("Management", "Star Citizen"), "Tracking of joins and lea[ves in an interactive timeline format, viewable on coolbot.dev" ,
            List.of(FeatureOption.role(true).withDescription("Users with these roles are able to view timelines on coolbot.dev")), "VC Timelines"),
    TRACKR(List.of("Game", "Star Citizen"), "An implementation of the TrackR2 for Star Citizen API" ,
            List.of(FeatureOption.textChannel().withName("ac_channel").withDescription("The channel where Arena Commander kills will be posted, can be the same as PU")
                    , FeatureOption.textChannel().withName("pu_channel").withDescription("The channel where Persistent Universe kills will be posted, can be the same as AC")), "TrackR"),
    ACTIVITYMONITOR(List.of("Management", "Utility", "Star Citizen"), "Track member lifecycle and inactivity while preserving automatic role removal and restoration",
            List.of(FeatureOption.textChannel().withName("log_channel").withDescription("The channel where activity logs (role removal and restoration) will be posted to"),
            new FeatureOption(OptionType.INTEGER, null, "cutoff", "14", 1, 9999, "The number of days after which a user is considered inactive"),
                    FeatureOption.role().withName("inactive_role").withDescription("The roles inactive members will be assigned"),
            new FeatureOption(OptionType.BOOLEAN, null, "showhierarchyerrors", "false", "Show hirearchy errors (the bot cannot manage members roles who have a higher role than itself)"),
            FeatureOption.role(true).withName("ignored_roles").withDescription("Roles that should be ignored by lifecycle inactivity automation").withOptional(true)), "Lifecycle"),
    AUTOPTT(List.of("Management"), "Automatically enable or disable push to talk for voice channels once they pass a threshold of users",
            List.of(FeatureOption.category(true).withName("categories").withDescription("Categories that will be affected by auto-push to talk"),
                    FeatureOption.voiceChannel(true).withName("excluded_channels").withDescription("These channels will never be affected by auto-push to talk").withOptional(true),
                    FeatureOption.role(true).withName("immune_roles").withDescription("These roles will be immune to auto-push to talk."),
                    new FeatureOption(OptionType.INTEGER, null, "threshold", "10", 1, 9999, "Push to talk gets enabled at or above this number of users")), "Auto Push to Talk"),
    ANALYTICS(List.of("Management", "Utility"), "Track and analyze user engagement and activity metrics",
            List.of(FeatureOption.role(true).withName("view_role").withDescription("Users with these roles can view analytics data").withOptional(true),
                    FeatureOption.role(false).withName("leaderboard_role").withDescription("Role to assign to top users on the leaderboard").withOptional(true),
                    new FeatureOption(OptionType.INTEGER, null, "top_users_for_role", "0", 1, 100, "Number of top users to assign the leaderboard role to").withOptional(true),
                    FeatureOption.role(true).withName("excluded_roles").withDescription("Users with these roles won't receive the leaderboard role (e.g. admins with high activity); they still appear on the leaderboard").withOptional(true)), "Analytics"),
    RSICOMPARE(List.of("Management", "Star Citizen"), "Compare Discord members with RSI organization roster",
            List.of(FeatureOption.role(true).withName("view_role").withDescription("Users with these roles can view RSI Compare").withOptional(true),
                    FeatureOption.textChannel().withName("report_channel").withDescription("Channel for daily reports and alerts").withOptional(true),
                    FeatureOption.role(false).withName("verified_role").withDescription("Role to assign to members who have verified their RSI account").withOptional(true)), "RSI Compare"),
    EXHANG(List.of("Game", "Star Citizen"), "Track the Executive Hangar status with live progress indicators in channel names",
            List.of(), "Executive Hangar", guild -> {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        // Create the exhang channel with initial status emoji
        String initialName = dev.coolbot.bot.utils.ExhangEmbedRunnable.generateChannelNameWithProgress();
        guild.createTextChannel(initialName).queue(channel -> {
            // Store channel ID and initial name in guild storage
            guildConfig.putStorageItem("exhang-channel-name", "channel-id", channel.getId()).updateSelf();
            guildConfig.putStorageItem("exhang-channel-name", "last-channel-name", initialName).updateSelf();
            // Send initial container message
            channel.sendMessage("").useComponentsV2().setComponents(dev.coolbot.bot.utils.ExhangEmbedRunnable.createExhangContainer(guildConfig)).queue(message -> {
                guildConfig.putStorageItem("exhang-channel-name", "message-id", message.getId()).updateSelf();
            });
        });
    }, guild -> {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        Map<String, Object> exhangStorage = guildConfig.getStorage("exhang-channel-name");
        if(exhangStorage != null && exhangStorage.containsKey("channel-id")){
            TextChannel channel = guild.getTextChannelById(exhangStorage.get("channel-id").toString());
            if(channel != null){
                channel.delete().queue();
            }
            guildConfig.setStorage("exhang-channel-name", new HashMap<>()).updateSelf();
        }
    }),
    LANDMINES(List.of("Fun"), "Place landmines in your chat", List.of(
            new FeatureOption(OptionType.INTEGER, null, "chance_percent", "5", 0, 100, "The percentage of messages which will trigger a landmine"),
            new FeatureOption(OptionType.INTEGER, null, "timeout_duration", "15", 0, 120, "The duration the user will be timed out for (seconds)"),
            FeatureOption.textChannel().withOptional(true).withAllowMultiple(true).withDescription("These channels will never be affected by landmines").withName("immune_channels"),
            FeatureOption.role().withOptional(true).withAllowMultiple(true).withDescription("Users with any of these roles can never step on a landmine").withName("immune_roles"))),
    ECONOMY(List.of("Fun", "Utility"), "Gambling and economy system with balance, loans, and casino games", List.of(
            FeatureOption.textChannel().withOptional(true).withDescription("Channel to post economy events (wins, losses, daily rewards, payments)").withName("feed_channel"))),
    VOTEROLE(List.of("Fun", "Utility"), "Vote for users to assign them a role - the user with the most votes gets the role", List.of(
            FeatureOption.role().withDescription("The role that will be assigned to the user with the most votes"))),
    GUILD_KB(List.of("Utility"), "Server-specific knowledge base articles with optional AI-generated drafts from channel context",
            List.of(
                    FeatureOption.role(true).withName("edit_role").withDescription("Users with these roles can create, update, and delete KB articles"),
                    FeatureOption.role(true).withName("view_role").withDescription("If set, only users with these roles or edit_role can view KB articles").withOptional(true),
                    new FeatureOption(OptionType.BOOLEAN, null, "ai_summaries", "false", "Allow AI-generated article summaries (Generate summary on edit)")),
            "Guild KB"),
    VOICE_COORDINATION(List.of("Utility", "Management"), "Voice relays with pooled bot identities, standalone setups and roster automation. Manage saved relays in Comms.",
            List.of(FeatureOption.role(true).withName("manage_role").withDescription("Members with these roles can manage Comms relays and view the identity pool").withOptional(true)), "Comms"),
    CCU_LISTINGS(List.of("Game", "Star Citizen"), "Member CCU listings: allow your members to list their CCUs in your server",
            List.of(), "CCU listings");

    /** Status and message for dashboard (deprecated/disabled features). */
    private static final Map<GuildFeatureType, FeatureStatus> FEATURE_STATUS = new EnumMap<>(GuildFeatureType.class);
    private static final Map<GuildFeatureType, String> FEATURE_STATUS_MESSAGE = new HashMap<>();

    static {
        FEATURE_STATUS.put(WARFRAME, FeatureStatus.DISABLED);
        FEATURE_STATUS_MESSAGE.put(WARFRAME, "Non-functional; DE broke Warframe worldstate.");

        FEATURE_STATUS.put(FORTNITE, FeatureStatus.DISABLED);
        FEATURE_STATUS_MESSAGE.put(FORTNITE, "Temporarily Non-functional; not in use, will take a look when time allows.");

        FEATURE_STATUS.put(TRACKR, FeatureStatus.DISABLED);
        FEATURE_STATUS_MESSAGE.put(TRACKR, "Non-functional; CIG broke kill tracking.");
    }

    private final List<FeatureOption> options;
    private String customName;
    private Consumer<Guild> onEnable;
    private Consumer<Guild> onDisable;
    private List<String> tags;
    private String description;

    GuildFeatureType(List<String> tags, String description, List<FeatureOption> options) {
        this.tags = tags;
        this.description = description;
        this.options = options;

    }

    GuildFeatureType(List<String> tags,String description, List<FeatureOption> options, String customName) {
        this.tags = tags;
        this.description = description;
        this.options = options;
        this.customName = customName;
        this.onEnable = null;
        this.onDisable = null;
    }

    GuildFeatureType(List<String> tags, String description, List<FeatureOption> options, String customName, Consumer<Guild> onEnable, Consumer<Guild> onDisable) {
        this.tags = tags;
        this.description = description;
        this.options = options;
        this.customName = customName;
        this.onEnable = onEnable;
        this.onDisable = onDisable;
    }

    GuildFeatureType() {
        options = new ArrayList<>();
    }

    GuildFeatureType(String customName) {
        options = new ArrayList<>();
        this.customName = customName;
    }

    public List<FeatureOption> options() {
        return options;
    }

    public String getName() {
        if (customName == null) {
            return toString();
        } else {
            return customName;
        }
    }

    public String getDescription() {
        if (description != null && description.contains("coolbot.dev") && dev.coolbot.bot.Bot.config != null) {
            return description.replace("coolbot.dev", dev.coolbot.bot.Bot.config.getDashboardHost());
        }
        return description;
    }

    public List<String> getTags() {
        return tags;
    }

    public Consumer<Guild> getOnEnable() {
        return onEnable;
    }

    public Consumer<Guild> getOnDisable() {
        return onDisable;
    }

    /** Status for dashboard display (active, deprecated, disabled). */
    public FeatureStatus getFeatureStatus() {
        return FEATURE_STATUS.getOrDefault(this, FeatureStatus.ACTIVE);
    }

    /** Optional message explaining deprecated/disabled state. */
    public String getFeatureStatusMessage() {
        return FEATURE_STATUS_MESSAGE.get(this);
    }
}
