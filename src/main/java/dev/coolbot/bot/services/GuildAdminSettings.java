package dev.coolbot.bot.services;

import com.google.gson.*;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.*;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Server-owned feature definitions, guild-local values and stable revision tokens. */
public final class GuildAdminSettings {
    private static final Gson GSON = GsonUtils.getGson();
    private GuildAdminSettings() {}

    public static String revision(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical(GSON.toJsonTree(value)).toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static JsonElement canonical(JsonElement value) {
        if (value.isJsonObject()) {
            JsonObject sorted = new JsonObject();
            new TreeSet<>(value.getAsJsonObject().keySet()).forEach(key -> sorted.add(key, canonical(value.getAsJsonObject().get(key))));
            return sorted;
        }
        if (value.isJsonArray()) {
            JsonArray values = new JsonArray();
            value.getAsJsonArray().forEach(item -> values.add(canonical(item)));
            return values;
        }
        return value;
    }

    public static Set<GuildFeature> normalizeFeatures(Guild guild, Set<GuildFeature> submitted) {
        if (submitted == null) throw new IllegalArgumentException("features is required");
        Set<GuildFeatureType> seen = EnumSet.noneOf(GuildFeatureType.class);
        Set<GuildFeature> result = new LinkedHashSet<>();
        for (GuildFeature feature : submitted) {
            if (feature == null || feature.type == null || !seen.add(feature.type)) throw new IllegalArgumentException("Feature types must be valid and unique");
            GuildFeature clean = new GuildFeature(feature.type.name(), new LinkedHashSet<>());
            clean.enabled = feature.enabled;
            Set<String> names = new HashSet<>();
            for (FeatureOption input : feature.getOptions()) {
                String optionName = resolveOptionName(feature.type, input.name);
                if (optionName == null) continue; // obsolete legacy option (e.g. TICKETS.category)
                FeatureOption definition = feature.type.options().stream().filter(d -> d.name.equals(optionName)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown option: " + feature.type + "." + input.name));
                // Prefer the first value when a legacy alias and canonical name both appear
                if (!names.add(optionName)) continue;
                FeatureOption option = definition.copy();
                List<String> values = input.getValues().stream().filter(GuildAdminSettings::configured).toList();
                if (!definition.isAllowMultiple() && values.size() > 1) throw new IllegalArgumentException(featurePath(feature, optionName) + ": accepts one value");
                if (values.size() > 100) throw new IllegalArgumentException(featurePath(feature, optionName) + ": too many values");
                for (String value : values) validateValue(guild, feature, definition, value, values);
                option.setValue(values.toArray(String[]::new));
                clean.setOption(option);
            }
            for (FeatureOption definition : feature.type.options()) if (!names.contains(definition.name)) clean.setOption(definition.copy());
            result.add(clean);
        }
        if(!seen.contains(GuildFeatureType.VOICE_COORDINATION)){
            var config=dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID(guild.getId());
            GuildFeature voice=config.getFeatures()==null?null:config.getFeatures().stream().filter(f->f.type==GuildFeatureType.VOICE_COORDINATION).findFirst().orElse(null);
            if(voice==null){voice=new GuildFeature("VOICE_COORDINATION",new LinkedHashSet<>());}
            result.add(voice);
        }
        return result;
    }

    public static boolean configured(String value) {
        return value != null && !value.isBlank() && !Set.of("DEFAULT_VALUE", "unknown", "null", "undefined").contains(value);
    }

    /**
     * Maps legacy persisted option names onto the current schema.
     * Returns {@code null} when the option was removed and should be dropped.
     */
    static String resolveOptionName(GuildFeatureType type, String name) {
        if (name == null || name.isBlank()) return null;
        if (type == GuildFeatureType.TICKETS) {
            return switch (name) {
                case "role" -> "manager_role";
                case "channel" -> "transcript_channel";
                case "category" -> null;
                default -> name;
            };
        }
        return name;
    }

    /**
     * Rewrites a TICKETS feature's options from the pre-category-overrides schema
     * ({@code role}/{@code channel}/{@code category}) to {@code manager_role}/{@code transcript_channel}.
     *
     * @return true if options changed
     */
    public static boolean migrateTicketsFeatureOptions(GuildFeature feature) {
        if (feature == null || feature.type != GuildFeatureType.TICKETS) return false;
        List<FeatureOption> templates = GuildFeatureType.TICKETS.options();
        FeatureOption managerTemplate = templates.stream().filter(o -> "manager_role".equals(o.name)).findFirst().orElse(null);
        FeatureOption transcriptTemplate = templates.stream().filter(o -> "transcript_channel".equals(o.name)).findFirst().orElse(null);
        if (managerTemplate == null || transcriptTemplate == null) return false;

        List<String> managerValues = new ArrayList<>();
        List<String> transcriptValues = new ArrayList<>();
        boolean onlyCanonical = true;
        for (FeatureOption option : feature.getOptions()) {
            if (option == null || option.name == null) continue;
            String resolved = resolveOptionName(GuildFeatureType.TICKETS, option.name);
            if (resolved == null) {
                onlyCanonical = false;
                continue;
            }
            if (!resolved.equals(option.name)) onlyCanonical = false;
            List<String> values = option.getValues().stream().filter(GuildAdminSettings::configured).toList();
            if ("manager_role".equals(resolved)) {
                for (String value : values) if (!managerValues.contains(value)) managerValues.add(value);
            } else if ("transcript_channel".equals(resolved)) {
                for (String value : values) if (!transcriptValues.contains(value)) transcriptValues.add(value);
            } else {
                onlyCanonical = false;
            }
        }

        Set<String> currentNames = new HashSet<>();
        for (FeatureOption option : feature.getOptions()) {
            if (option != null && option.name != null) currentNames.add(option.name);
        }
        boolean shapeOk = currentNames.equals(Set.of("manager_role", "transcript_channel")) && onlyCanonical
            && feature.getOptions().size() == 2;
        if (shapeOk) return false;

        FeatureOption manager = managerTemplate.copy();
        FeatureOption transcript = transcriptTemplate.copy();
        manager.setValue(managerValues.toArray(String[]::new));
        transcript.setValue(transcriptValues.toArray(String[]::new));
        feature.setOptions(new LinkedHashSet<>(List.of(manager, transcript)));
        return true;
    }

    private static String featurePath(GuildFeature feature, String optionName) {
        return feature.getName() + " > " + optionName;
    }

    private static void validateValue(Guild guild, GuildFeature feature, FeatureOption option, String value, List<String> allValues) {
        String path = featurePath(feature, option.name);
        if (value.length() > 2000) throw new IllegalArgumentException(path + ": value is too long");
        switch (option.type) {
            case BOOLEAN -> {
                if (!value.equals("true") && !value.equals("false")) throw new IllegalArgumentException(path + ": must be true or false");
            }
            case INTEGER -> {
                int number;
                try { number = Integer.parseInt(value); } catch (NumberFormatException e) { throw new IllegalArgumentException(path + ": must be an integer"); }
                if (!Objects.equals(value, option.getValue()) && (option.getMin() != 0 || option.getMax() != 0) && (number < option.getMin() || number > option.getMax()))
                    throw new IllegalArgumentException(path + ": must be between " + option.getMin() + " and " + option.getMax());
            }
            case CHANNEL -> {
                if (!feature.enabled) break;
                var channel = guild.getGuildChannelById(value);
                String channelKind = option.channelType != null ? option.channelType.name() + " channel" : "Channel";
                if (channel == null) {
                    throw missingEntity(guild, feature, option, channelKind, value, allValues);
                }
                if (option.channelType != null && channel.getType() != option.channelType) {
                    Log.warn(String.format(
                        "GuildAdminSettings invalid channel type guild=%s feature=%s option=%s expected=%s actual=%s id=%s submittedValues=%s",
                        guild.getId(), feature.type, option.name, option.channelType, channel.getType(), value, allValues
                    ));
                    throw new IllegalArgumentException(path + ": Choose a valid " + channelKind + " (" + value + ")");
                }
                if (!guild.getSelfMember().hasAccess(channel)) throw new IllegalArgumentException(path + ": Bot cannot access " + channel.getName());
            }
            case ROLE -> {
                if (feature.enabled && guild.getRoleById(value) == null) {
                    throw missingEntity(guild, feature, option, "Role", value, allValues);
                }
            }
            default -> { }
        }
    }

    private static IllegalArgumentException missingEntity(Guild guild, GuildFeature feature, FeatureOption option, String kind, String value, List<String> allValues) {
        String message = featurePath(feature, option.name) + ": " + kind + " no longer exists.";
        Log.warn(String.format(
            "GuildAdminSettings missing entity guild=%s guildName=%s feature=%s featureEnabled=%s option=%s optionType=%s missingId=%s submittedValues=%s roleCount=%d channelCount=%d message=%s",
            guild.getId(),
            guild.getName(),
            feature.type,
            feature.enabled,
            option.name,
            option.type,
            value,
            allValues,
            guild.getRoles().size(),
            guild.getChannels().size(),
            message
        ));
        return new IllegalArgumentException(message + " (" + value + ")");
    }

    public static Role assignableRole(Guild guild, String id) {
        Role role = guild.getRoleById(id);
        if (role == null || role.isPublicRole() || role.isManaged() || !guild.getSelfMember().hasPermission(Permission.MANAGE_ROLES) || !guild.getSelfMember().canInteract(role))
            throw new IllegalArgumentException("Choose a role the bot can assign");
        return role;
    }

    public static void validateRequired(Guild guild, Set<GuildFeature> features, List<dev.coolbot.bot.utils.VCManagerRouteSupport.Route> routes) {
        for (GuildFeature feature : features) {
            if (!feature.enabled || feature.type.getFeatureStatus() == FeatureStatus.DISABLED) continue;
            for (FeatureOption option : feature.getOptions()) {
                if (feature.type == GuildFeatureType.VCMAN && Set.of("category", "voice_channel").contains(option.name) && !routes.isEmpty()) continue;
                if (feature.type == GuildFeatureType.AI && option.name.equals("embedding_channels") && !"true".equals(feature.getOption("embeddings_enabled").getValue())) continue;
                if (!option.isOptional() && option.getValues().isEmpty()) throw new IllegalArgumentException(feature.getName() + ": " + option.name + " is required");
                if ((feature.type == GuildFeatureType.AUTOROLE && option.name.equals("role"))
                    || (feature.type == GuildFeatureType.ACTIVITYMONITOR && option.name.equals("inactive_role"))
                    || (feature.type == GuildFeatureType.ANALYTICS && option.name.equals("leaderboard_role"))
                    || (feature.type == GuildFeatureType.RSICOMPARE && option.name.equals("verified_role"))
                    || (feature.type == GuildFeatureType.VOTEROLE && option.name.equals("role"))) {
                    for (String id : option.getValues()) assignableRole(guild, id);
                }
            }
        }
    }

    public static GuildConfig detached(org.bson.Document doc) {
        GuildConfig config = GSON.fromJson(doc.toJson(), GuildConfig.class);
        config.capturePersistedSnapshot(doc);
        return config;
    }
}
