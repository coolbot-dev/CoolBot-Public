package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiProfileScrapeResult;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import dev.coolbot.bot.utils.Log;

import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Handles rsi_verify_modal - processes RSI handle submission and verifies code on profile.
 */
public class RsiVerifyModalHandler implements IModalInteraction {

    private final RsiLinkRepository rsiLinkRepo = new RsiLinkRepository();
    private final RsiProfileScraper scraper = new RsiProfileScraper();
    private final RsiCompareConfigService configService = new RsiCompareConfigService();

    @Override
    public void handle(ModalInteractionContext ctx) {
        String modalId = ctx.getEvent().getModalId();
        if (!modalId.startsWith("rsi_verify_modal:")) {
            return;
        }
        String[] parts = modalId.split(":");
        if (parts.length < 3) {
            ctx.respond("Invalid modal.");
            return;
        }
        String guildId = parts[1];
        String discordUserId = parts[2];

        var mapping = ctx.getEvent().getValue("rsi_handle");
        String rsiHandle = mapping != null ? mapping.getAsString() : null;
        if (rsiHandle == null || rsiHandle.isBlank()) {
            ctx.respond("Please enter your RSI handle.");
            return;
        }
        final String handle = RsiProfileScraper.sanitizeHandle(rsiHandle);
        if (handle == null) {
            ctx.respond("Please enter a valid RSI handle (letters, numbers, _ or -; no @).");
            return;
        }

        Optional<RsiLink> linkOpt = rsiLinkRepo.getByGuildAndUser(guildId, discordUserId);
        if (linkOpt.isEmpty() || linkOpt.get().isVerified()) {
            ctx.respond("No pending verification found. Run /rsi link again.");
            return;
        }

        final RsiLink link = linkOpt.get();
        final String code = link.getCode();
        if (code == null || code.isBlank()) {
            ctx.respond("Verification expired. Run /rsi link again.");
            return;
        }

        ctx.getEvent().deferReply(true).queue(hook -> {
            RsiProfileScrapeResult scrape = scraper.verifyCodeOnProfileFull(handle, code);
            boolean verified = scrape.isCodeVerified();
            if (verified) {
                // Prefer RSI's canonical handle from the profile URL/page over the typed input
                final String linkedHandle = scrape.getCanonicalHandle() != null
                        ? scrape.getCanonicalHandle()
                        : handle;
                try {
                    long enlistedMs = scrape.getEnlistedAtEpochMillis();
                    rsiLinkRepo.verify(link, linkedHandle, enlistedMs);
                    String roleOrNicknameNote = null;
                    try {
                        Guild guild = ctx.getEvent().getGuild();
                        if (guild != null) {
                            Member member = guild.getMemberById(discordUserId);
                            if (member != null) {
                                GuildConfig guildConfig = ctx.getGuildConfig();
                                var config = configService.get(guild.getId());
                                if (config != null && config.isSyncNicknameOnLink()) {
                                    Member self = guild.getSelfMember();
                                    if (self != null) {
                                        int memberHighest = member.getRoles().stream().mapToInt(r -> r.getPosition()).max().orElse(0);
                                        int selfHighest = self.getRoles().stream().mapToInt(r -> r.getPosition()).max().orElse(0);
                                        if (memberHighest < selfHighest) {
                                            member.modifyNickname(linkedHandle).queue(
                                                null,
                                                err -> Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: nickname sync failed for %s: %s", linkedHandle, err.getMessage())
                                            );
                                        }
                                    }
                                }
                                if (guildConfig != null && guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled()) {
                                    GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
                                    if (feature != null) {
                                        String verifiedRoleId = feature.getOption("verified_role") != null ? feature.getOption("verified_role").getValue() : null;
                                        if (verifiedRoleId != null && !verifiedRoleId.isBlank() && !"DEFAULT_VALUE".equals(verifiedRoleId) && !"unknown".equals(verifiedRoleId)) {
                                            Role verifiedRole = guild.getRoleById(verifiedRoleId);
                                            if (verifiedRole != null && !member.getRoles().contains(verifiedRole)) {
                                                Member self = guild.getSelfMember();
                                                if (self != null && self.canInteract(verifiedRole)) {
                                                    guild.addRoleToMember(member, verifiedRole).queue(
                                                        null,
                                                        err -> Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: verified role add failed for %s: %s", linkedHandle, err.getMessage())
                                                    );
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (HierarchyException e) {
                        roleOrNicknameNote = "The verified role could not be added and your nickname could not be set to your RSI name because your highest role is above the bot's, ask an admin to move CoolBot's role above yours in Server Settings.";
                        Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: hierarchy exception for %s: %s", linkedHandle, e.getMessage());
                    } catch (Throwable t) {
                        Log.error("RSI verification: role/nickname update failed for " + linkedHandle + ": " + t.getMessage(), t);
                    }
                    String successMsg = "Verified! Your RSI account **" + linkedHandle + "** is now linked.";
                    if (roleOrNicknameNote != null) successMsg += " " + roleOrNicknameNote;
                    hook.sendMessage(successMsg).setEphemeral(true).queue();
                } catch (Throwable t) {
                    Log.error("RSI verification: save link or reply failed for " + linkedHandle + ": " + t.getMessage(), t);
                    hook.sendMessage("Verification succeeded but saving the link failed. Please run /rsi link again or ask an admin.").setEphemeral(true).queue();
                }
            } else {
                String profileUrl = "https://robertsspaceindustries.com/en/citizens/" + handle;
                Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification failed: handle=%s code=%s profileUrl=%s", handle, code, profileUrl);
                hook.sendMessage("Could not find the verification code on your RSI profile. Make sure you added **CoolBot: " + code + "** to your bio at " + profileUrl + " and try again.").setEphemeral(true).queue();
            }
        });
    }

    @Override
    public String getName() {
        return "rsi_verify_modal";
    }
}
