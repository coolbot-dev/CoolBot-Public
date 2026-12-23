package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildBrandingProfileUtils;
import dev.coolbot.bot.db.objects.GuildBrandingProfile;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Icon;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.SelfMember;
import net.dv8tion.jda.api.entities.User;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GuildBrandingService {
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;

    private record PreparedImageAsset(String value, byte[] bytes, String error) {
        private boolean hasError() {
            return error != null && !error.isBlank();
        }
    }

    public GuildBrandingProfile getProfile(String guildId) {
        return GuildBrandingProfileUtils.getOrCreate(guildId);
    }

    public GuildBrandingProfile saveProfile(String guildId, Map<String, Object> body) {
        GuildBrandingProfile profile = getProfile(guildId);
        profile.setGuildId(guildId);
        profile.setNickname(normalizeString(body.get("nickname")));
        profile.setBio(normalizeString(body.get("bio")));
        profile.setAvatarUrl(normalizeString(body.get("avatarUrl")));
        profile.setBannerUrl(normalizeString(body.get("bannerUrl")));
        profile.setResetNickname(getBoolean(body.get("resetNickname")));
        profile.setResetBio(getBoolean(body.get("resetBio")));
        profile.setResetAvatar(getBoolean(body.get("resetAvatar")));
        profile.setResetBanner(getBoolean(body.get("resetBanner")));
        GuildBrandingProfileUtils.update(profile);
        return profile;
    }

    public Map<String, Object> getBrandingView(Guild guild) {
        String guildId = guild.getId();
        GuildBrandingProfile profile = getProfile(guildId);
        Map<String, Object> payload = new HashMap<>();
        payload.put("profile", profile);
        payload.put("currentBotProfile", buildCurrentBotProfile(guild, profile));
        payload.put("applyStatus", buildApplyStatus(profile));
        payload.put("capabilities", buildCapabilities(guild));
        return payload;
    }

    /**
     * Resets the bot's nickname, avatar, bio, and banner in this guild to default (Discord default / no custom).
     * Also updates the stored profile to "all reset" so the dashboard shows defaults.
     * Call when entitlement is revoked or subscription ends.
     */
    public void resetBrandingToDefault(Guild guild) {
        String guildId = guild.getId();
        GuildBrandingProfile profile = getProfile(guildId);
        profile.setNickname(null);
        profile.setBio(null);
        profile.setAvatarUrl(null);
        profile.setBannerUrl(null);
        profile.setResetNickname(true);
        profile.setResetBio(true);
        profile.setResetAvatar(true);
        profile.setResetBanner(true);
        profile.setLastAppliedAt(System.currentTimeMillis());
        profile.setLastAppliedBy("system");
        profile.setLastApplyStatus("reset");
        profile.setLastApplyError(null);
        profile.setLastAppliedSnapshot(buildSnapshot(profile));
        GuildBrandingProfileUtils.update(profile);

        applyToDiscord(guild, profile);
    }

    public Map<String, Object> applyBranding(Guild guild, String actorUserId) {
        String guildId = guild.getId();
        GuildBrandingProfile profile = getProfile(guildId);

        Map<String, Object> results = applyToDiscord(guild, profile);
        List<String> errors = new ArrayList<>();
        for (Object value : results.values()) {
            if (value instanceof List<?> resultList) {
                for (Object entry : resultList) {
                    if (entry instanceof Map<?, ?> entryMap) {
                        collectErrorsFromResultMap(entryMap, errors);
                    }
                }
                continue;
            }
            if (value instanceof Map<?, ?> resultMap) {
                collectErrorsFromResultMap(resultMap, errors);
            }
        }

        profile.setLastAppliedAt(System.currentTimeMillis());
        profile.setLastAppliedBy(actorUserId);
        profile.setLastApplyStatus(errors.isEmpty() ? "success" : hasSuccessfulResult(results) ? "partial" : "failed");
        profile.setLastApplyError(errors.isEmpty() ? null : String.join(" | ", errors));
        profile.setLastAppliedSnapshot(buildSnapshot(profile));
        profile.setLastApplyResults(results);
        GuildBrandingProfileUtils.update(profile);

        Map<String, Object> response = new HashMap<>();
        response.put("results", results);
        response.put("profile", profile);
        response.put("applyStatus", buildApplyStatus(profile));
        response.put("currentBotProfile", buildCurrentBotProfile(guild, profile));
        return response;
    }

    /** Applies the given profile to the bot (and workers) in Discord. No entitlement check, no profile save. */
    private Map<String, Object> applyToDiscord(Guild guild, GuildBrandingProfile profile) {
        SelfMember selfMember = guild.getSelfMember();
        Object manager = selfMember.getManager();
        Map<String, Object> results = new LinkedHashMap<>();
        PreparedImageAsset avatarAsset = prepareImageAsset(profile.isResetAvatar() ? null : profile.getAvatarUrl());
        PreparedImageAsset bannerAsset = prepareImageAsset(profile.isResetBanner() ? null : profile.getBannerUrl());

        results.put("nickname", applyTextField(manager, "setNickname", profile.isResetNickname() ? null : profile.getNickname()));
        results.put("bio", applyTextField(manager, "setBio", profile.isResetBio() ? null : profile.getBio()));
        results.put("avatar", applyImageField(manager, "setAvatar", avatarAsset));
        results.put("banner", applyImageField(manager, "setBanner", bannerAsset));
        results.put("workers", applyWorkerBranding(guild, profile, avatarAsset, bannerAsset));
        return results;
    }

    public Map<String, Object> buildApplyStatus(GuildBrandingProfile profile) {
        Map<String, Object> status = new HashMap<>();
        status.put("lastAppliedAt", profile.getLastAppliedAt());
        status.put("lastAppliedBy", profile.getLastAppliedBy());
        status.put("lastApplyStatus", profile.getLastApplyStatus());
        status.put("lastApplyError", profile.getLastApplyError());
        status.put("lastAppliedSnapshot", profile.getLastAppliedSnapshot());
        status.put("lastApplyResults", profile.getLastApplyResults());
        return status;
    }

    public Map<String, Object> buildCapabilities(Guild guild) {
        SelfMember selfMember = guild.getSelfMember();
        Map<String, Object> capabilities = new HashMap<>();
        capabilities.put("canManageNickname", selfMember != null && selfMember.hasPermission(net.dv8tion.jda.api.Permission.NICKNAME_MANAGE));
        capabilities.put("supportsBio", hasManagerMethod(selfMember, "setBio", String.class));
        capabilities.put("supportsAvatar", hasManagerMethod(selfMember, "setAvatar", Icon.class));
        capabilities.put("supportsBanner", hasManagerMethod(selfMember, "setBanner", Icon.class));
        return capabilities;
    }

    private boolean hasManagerMethod(SelfMember selfMember, String methodName, Class<?> argType) {
        if (selfMember == null) return false;
        try {
            selfMember.getManager().getClass().getMethod(methodName, argType);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private Map<String, Object> buildCurrentBotProfile(Guild guild, GuildBrandingProfile profile) {
        SelfMember selfMember = guild.getSelfMember();
        User selfUser = selfMember.getUser();
        Map<String, Object> current = new HashMap<>();
        current.put("nickname", selfMember.getNickname());
        current.put("effectiveName", selfMember.getEffectiveName());
        current.put("avatarUrl", selfUser.getEffectiveAvatarUrl());
        current.put("bannerUrl", tryGetter(selfMember, "getBannerUrl"));
        current.put("bio", tryGetter(selfMember, "getBio"));
        if (current.get("bannerUrl") == null) {
            current.put("bannerUrl", valueFromSnapshot(profile, "bannerUrl"));
        }
        if (current.get("bio") == null) {
            current.put("bio", valueFromSnapshot(profile, "bio"));
        }
        return current;
    }

    private Object valueFromSnapshot(GuildBrandingProfile profile, String key) {
        return profile.getLastAppliedSnapshot().get(key);
    }

    private Object tryGetter(Object target, String methodName) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(methodName);
            return method.invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Map<String, Object> buildSnapshot(GuildBrandingProfile profile) {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("nickname", profile.isResetNickname() ? null : profile.getNickname());
        snapshot.put("bio", profile.isResetBio() ? null : profile.getBio());
        snapshot.put("avatarUrl", profile.isResetAvatar() ? null : profile.getAvatarUrl());
        snapshot.put("bannerUrl", profile.isResetBanner() ? null : profile.getBannerUrl());
        return snapshot;
    }

    private void collectErrorsFromResultMap(Map<?, ?> resultMap, List<String> errors) {
        Object ok = resultMap.get("ok");
        if (!(ok instanceof Boolean) || !((Boolean) ok)) {
            Object error = resultMap.get("error");
            if (error instanceof String errorString && !errorString.isBlank()) {
                errors.add(errorString);
            }
        }
    }

    private boolean hasSuccessfulResult(Map<String, Object> results) {
        for (Object value : results.values()) {
            if (value instanceof Map<?, ?> resultMap && isResultMapOk(resultMap)) {
                return true;
            }
            if (value instanceof List<?> resultList) {
                for (Object entry : resultList) {
                    if (entry instanceof Map<?, ?> resultMap && isResultMapOk(resultMap)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isResultMapOk(Map<?, ?> resultMap) {
        Object ok = resultMap.get("ok");
        return ok instanceof Boolean && (Boolean) ok;
    }

    private List<Map<String, Object>> applyWorkerBranding(Guild guild, GuildBrandingProfile profile, PreparedImageAsset avatarAsset, PreparedImageAsset bannerAsset) {
        List<JDA> sortedWorkers = Bot.slimJDAs.stream()
                .sorted(Comparator.comparing(jda -> jda.getSelfUser().getId()))
                .toList();
        List<Map<String, Object>> workerResults = new ArrayList<>();

        for (int index = 0; index < sortedWorkers.size(); index++) {
            JDA workerJda = sortedWorkers.get(index);
            Guild workerGuild = workerJda.getGuildById(guild.getId());
            if (workerGuild == null) {
                Map<String, Object> workerResult = new LinkedHashMap<>();
                workerResult.put("workerIndex", index + 1);
                workerResult.put("botUserId", workerJda.getSelfUser().getId());
                workerResult.put("botName", workerJda.getSelfUser().getName());
                workerResult.put("ok", false);
                workerResult.put("error", "Worker bot is not in this guild.");
                workerResults.add(workerResult);
                continue;
            }

            SelfMember workerSelfMember = workerGuild.getSelfMember();
            Object workerManager = workerSelfMember.getManager();
            String workerNickname = profile.isResetNickname()
                    ? null
                    : buildWorkerNickname(profile.getNickname(), index + 1);

            Map<String, Object> workerResult = new LinkedHashMap<>();
            workerResult.put("workerIndex", index + 1);
            workerResult.put("botUserId", workerJda.getSelfUser().getId());
            workerResult.put("botName", workerJda.getSelfUser().getName());
            workerResult.put("nickname", applyTextField(workerManager, "setNickname", workerNickname));
            workerResult.put("bio", applyTextField(workerManager, "setBio", profile.isResetBio() ? null : profile.getBio()));
            workerResult.put("avatar", applyImageField(workerManager, "setAvatar", avatarAsset));
            workerResult.put("banner", applyImageField(workerManager, "setBanner", bannerAsset));
            workerResult.put("ok", workerFieldResultsOk(workerResult));
            if (!Boolean.TRUE.equals(workerResult.get("ok"))) {
                workerResult.put("error", "One or more worker branding fields failed.");
            }
            workerResults.add(workerResult);
        }

        return workerResults;
    }

    private boolean workerFieldResultsOk(Map<String, Object> workerResult) {
        return isFieldOk(workerResult.get("nickname"))
                && isFieldOk(workerResult.get("bio"))
                && isFieldOk(workerResult.get("avatar"))
                && isFieldOk(workerResult.get("banner"));
    }

    private boolean isFieldOk(Object fieldResult) {
        if (!(fieldResult instanceof Map<?, ?> resultMap)) {
            return false;
        }
        Object ok = resultMap.get("ok");
        return ok instanceof Boolean && (Boolean) ok;
    }

    private String buildWorkerNickname(String nickname, int workerIndex) {
        String baseName = (nickname == null || nickname.isBlank()) ? "Cool Bot" : nickname.trim();
        String suffix = " - Worker " + workerIndex;
        int maxBaseLength = 32 - suffix.length();
        if (maxBaseLength < 1) {
            return suffix.substring(Math.max(0, suffix.length() - 32));
        }
        if (baseName.length() > maxBaseLength) {
            baseName = baseName.substring(0, maxBaseLength).trim();
        }
        return baseName + suffix;
    }

    private Map<String, Object> applyTextField(Object manager, String methodName, String value) {
        Map<String, Object> result = new HashMap<>();
        try {
            Method method = manager.getClass().getMethod(methodName, String.class);
            Object action = method.invoke(manager, value);
            invokeComplete(action);
            result.put("ok", true);
            result.put("value", value);
        } catch (NoSuchMethodException e) {
            result.put("ok", false);
            result.put("error", methodName + " is not supported by this JDA build.");
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", rootMessage(e));
        }
        return result;
    }

    private PreparedImageAsset prepareImageAsset(String value) {
        if (value == null) {
            return new PreparedImageAsset(null, null, null);
        }

        try {
            return new PreparedImageAsset(value, downloadImage(value), null);
        } catch (Exception e) {
            return new PreparedImageAsset(value, null, rootMessage(e));
        }
    }

    private Map<String, Object> applyImageField(Object manager, String methodName, PreparedImageAsset asset) {
        Map<String, Object> result = new HashMap<>();
        try {
            Method method = manager.getClass().getMethod(methodName, Icon.class);
            if (asset != null && asset.hasError()) {
                result.put("ok", false);
                result.put("error", asset.error());
                result.put("value", asset.value());
                return result;
            }

            Icon icon = asset == null || asset.value() == null ? null : Icon.from(asset.bytes());
            Object action = method.invoke(manager, icon);
            invokeComplete(action);
            result.put("ok", true);
            result.put("value", asset == null ? null : asset.value());
        } catch (NoSuchMethodException e) {
            result.put("ok", false);
            result.put("error", methodName + " is not supported by this JDA build.");
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", rootMessage(e));
        }
        return result;
    }

    private void invokeComplete(Object action) throws Exception {
        if (action == null) {
            return;
        }
        Method complete = action.getClass().getMethod("complete");
        complete.invoke(action);
    }

    private byte[] downloadImage(String urlValue) throws Exception {
        URL url = new URL(urlValue);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "CoolBot-Branding/1.0");

        int responseCode = connection.getResponseCode();
        if (responseCode < 200 || responseCode >= 300) {
            throw new IllegalStateException("Failed to download image: HTTP " + responseCode);
        }

        String contentType = connection.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalStateException("URL did not return an image.");
        }

        try (InputStream input = connection.getInputStream();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_IMAGE_BYTES) {
                    throw new IllegalStateException("Image exceeds 4MB limit.");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private String rootMessage(Exception exception) {
        Throwable current = exception;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() != null ? current.getMessage() : current.getClass().getSimpleName();
    }

    private boolean getBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String string) {
            return Boolean.parseBoolean(string);
        }
        return false;
    }

    private String normalizeString(Object value) {
        if (value == null) {
            return null;
        }
        String normalized = value.toString().trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
