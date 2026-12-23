package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.HttpUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.mediagallery.MediaGallery;
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.utils.FileUpload;

import java.util.*;
import java.util.Base64;
import java.util.stream.Collectors;

public class SpinButton implements IButtonInteraction {

    private static final String WHEELOFNAMES_API_URL = "https://wheelofnames.com/api/v2/wheels/animate";

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            long totalStartNs = System.nanoTime();
            if (!ctx.getArg(1).equals(ctx.getAuthorId())) {
                ctx.getEvent().reply("You cannot use this button!").setEphemeral(true).queue();
                return;
            }
            
            // Defer edit since API request can take time and we replace the original message.
            ctx.getEvent().deferEdit().queue();
            
            Message m = ctx.getMessage();
            String sourceMessageId = m.getId();
            long reactionsStartNs = System.nanoTime();
            List<User> complete = m.retrieveReactionUsers(Emoji.fromUnicode("\uD83D\uDEDE")).complete();
            long reactionsMs = (System.nanoTime() - reactionsStartNs) / 1_000_000;
            
            // Filter out bots
            List<User> participants = complete.stream()
                    .filter(user -> !user.isBot())
                    .collect(Collectors.toList());
            Log.info("SpinButton timing: retrieveReactionUsers=" + reactionsMs + "ms participants=" + participants.size()
                    + " messageId=" + sourceMessageId);
            
            if (participants.isEmpty()) {
                ctx.getEvent().getHook().sendMessage("No entries! Please react to the message first.").setEphemeral(true).queue();
                return;
            }
            
            // Pick random winner (will be overridden by API response if available)
            User winner = participants.get(new Random().nextInt(participants.size()));
            
            // Build wheel config for wheelofnames API
            Map<String, Object> requestBody = new HashMap<>();
            Map<String, Object> wheelConfig = new HashMap<>();
            wheelConfig.put("title", "Spin the Wheel");
            
            // Build entries from participants
            List<Map<String, Object>> entries = new ArrayList<>();
            for (User user : participants) {
                Map<String, Object> entry = new HashMap<>();
                entry.put("id", user.getId());
                entry.put("text", user.getName());
                entries.add(entry);
            }
            wheelConfig.put("entries", entries);
            requestBody.put("wheelConfig", wheelConfig);
            
            // Call wheelofnames API to create spin animation
            byte[] animationData = null;
            String animationFormat = "gif";
            boolean usedWheelApi = false;
            try {
                String jsonBody = GsonUtils.getGson().toJson(requestBody);
                
                Map<String, String> headers = new HashMap<>();
                headers.put("Content-Type", "application/json");
                
                // Add API key if configured
                String apiKey = Bot.config.getWheelofnamesAPIKey();
                if (apiKey != null && !apiKey.isEmpty() && !apiKey.equals("WHEELOFNAMES_API_KEY_HERE")) {
                    headers.put("x-api-key", apiKey);
                }
                
                String headersJson = GsonUtils.getGson().toJson(headers);
                
                // Increase timeout to 60 seconds since animation generation can take time
                long apiStartNs = System.nanoTime();
                HttpUtils.ApiResponse apiResponse = HttpUtils.makeRequest(WHEELOFNAMES_API_URL, "POST", headersJson, jsonBody, 60);
                long apiMs = (System.nanoTime() - apiStartNs) / 1_000_000;
                String body = apiResponse.getResponseBody() == null ? "" : apiResponse.getResponseBody();
                String bodyPreview = body.length() > 500 ? body.substring(0, 500) + "...(truncated)" : body;
                Log.info("SpinButton Wheel API response: status=" + apiResponse.getStatusCode()
                        + " success=" + apiResponse.isSuccess()
                        + " error=" + apiResponse.getErrorMessage()
                        + " body=" + bodyPreview);
                Log.info("SpinButton timing: wheelApiRequest=" + apiMs + "ms");
                
                if (apiResponse.isSuccess() && apiResponse.getResponseBody() != null) {
                    try {
                        long parseStartNs = System.nanoTime();
                        Map<String, Object> response = GsonUtils.getGson().fromJson(apiResponse.getResponseBody(), Map.class);
                        long parseMs = (System.nanoTime() - parseStartNs) / 1_000_000;
                        Log.info("SpinButton timing: wheelApiParse=" + parseMs + "ms");
                        
                        if (response != null) {
                            usedWheelApi = true;
                            // Get winner from API response if available
                            if (response.containsKey("winner")) {
                                try {
                                    Object winnerObj = response.get("winner");
                                    if (winnerObj instanceof Map) {
                                        Map<String, Object> winnerData = (Map<String, Object>) winnerObj;
                                        if (winnerData.containsKey("id")) {
                                            String winnerId = String.valueOf(winnerData.get("id"));
                                            for (User participant : participants) {
                                                if (participant.getId().equals(winnerId)) {
                                                    winner = participant;
                                                    break;
                                                }
                                            }
                                        } else if (winnerData.containsKey("text")) {
                                            // Try to match by text if ID is not available
                                            String winnerText = (String) winnerData.get("text");
                                            for (User participant : participants) {
                                                if (participant.getName().equals(winnerText)) {
                                                    winner = participant;
                                                    break;
                                                }
                                            }
                                        }
                                    } else if (winnerObj instanceof String) {
                                        // Winner might be returned as a string
                                        String winnerText = (String) winnerObj;
                                        for (User participant : participants) {
                                            if (participant.getName().equals(winnerText)) {
                                                winner = participant;
                                                break;
                                            }
                                        }
                                    }
                                } catch (Exception e) {
                                    // Failed to parse winner, continue with random selection
                                }
                            }
                            
                            // Decode base64 animation
                            if (response.containsKey("animation")) {
                                String base64Animation = (String) response.get("animation");
                                if (base64Animation != null && !base64Animation.isEmpty()) {
                                    try {
                                        long decodeStartNs = System.nanoTime();
                                        if (base64Animation.startsWith("data:")) {
                                            int commaIndex = base64Animation.indexOf(',');
                                            if (commaIndex > -1 && commaIndex < base64Animation.length() - 1) {
                                                base64Animation = base64Animation.substring(commaIndex + 1);
                                            }
                                        }
                                        animationData = Base64.getDecoder().decode(base64Animation);
                                        long decodeMs = (System.nanoTime() - decodeStartNs) / 1_000_000;
                                        
                                        // Check if it's WebP or GIF by magic bytes
                                        if (animationData.length > 12 && 
                                            animationData[0] == 'R' && animationData[1] == 'I' && 
                                            animationData[2] == 'F' && animationData[3] == 'F') {
                                            animationFormat = "webp";
                                        } else if (animationData.length > 6 && 
                                                   animationData[0] == 'G' && animationData[1] == 'I' && 
                                                   animationData[2] == 'F') {
                                            animationFormat = "gif";
                                        }
                                        Log.info("SpinButton: animation decoded format=" + animationFormat + " bytes=" + animationData.length);
                                        Log.info("SpinButton timing: animationDecode=" + decodeMs + "ms");
                                    } catch (Exception e) {
                                        // Failed to decode animation, continue without it
                                        Log.warn("SpinButton: failed to decode animation: " + e.getMessage());
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        // Failed to parse response, continue without animation
                    }
                }
            } catch (Exception e) {
                // Continue without animation if API call fails
                Log.warn("SpinButton Wheel API request failed: " + e.getMessage());
            }
            
            String authorId = ctx.getAuthorId();
            String attachmentName = animationData != null && animationData.length > 0 ? "wheel." + animationFormat : null;

            // Phase 1: fast result update without file upload.
            List<ContainerChildComponent> fastChildren = new ArrayList<>();
            fastChildren.add(TextDisplay.of("## Wheel Spin Results"));
            StringBuilder entriesText = new StringBuilder("### Entries:\n");
            for (User participant : participants) {
                entriesText.append(" - ").append(participant.getAsMention()).append("\n");
            }
            final String entriesTextValue = entriesText.toString();
            final User finalWinner = winner;
            final boolean finalUsedWheelApi = usedWheelApi;
            final byte[] finalAnimationData = animationData;
            final String finalAttachmentName = attachmentName;
            fastChildren.add(TextDisplay.of(entriesText.toString()));
            fastChildren.add(TextDisplay.of("### 🎉 Winner: " + finalWinner.getAsMention()));
            if (!finalUsedWheelApi) {
                fastChildren.add(TextDisplay.of("_Wheel animation unavailable. Used local random fallback._"));
            } else if (finalAttachmentName != null) {
                fastChildren.add(TextDisplay.of("_Rendering animation..._"));
            }
            fastChildren.add(ActionRow.of(
                Button.primary("spin:" + authorId, "Spin Again"),
                Button.secondary("spin_clear:" + authorId + ":" + sourceMessageId, "Clear Entries"),
                Button.danger("embed_del:" + authorId, "Delete")
            ));

            m.editMessage("")
                .useComponentsV2()
                .setComponents(Container.of(fastChildren))
                .queue(success -> {
                            long totalMs = (System.nanoTime() - totalStartNs) / 1_000_000;
                            Log.info("SpinButton: fast result update successful messageId=" + m.getId());
                            Log.info("SpinButton timing: totalToResultUpdate=" + totalMs + "ms");

                            // Phase 2: attach and render animation in a follow-up edit.
                            if (finalAnimationData == null || finalAnimationData.length == 0 || finalAttachmentName == null) {
                                Log.warn("SpinButton: no animation attached (animationData missing)");
                                return;
                            }

                            List<ContainerChildComponent> finalChildren = new ArrayList<>();
                            finalChildren.add(TextDisplay.of("## Wheel Spin Results"));
                            finalChildren.add(TextDisplay.of(entriesTextValue));
                            finalChildren.add(MediaGallery.of(List.of(MediaGalleryItem.fromUrl("attachment://" + finalAttachmentName))));
                            finalChildren.add(TextDisplay.of("### 🎉 Winner: " + finalWinner.getAsMention()));
                            if (!finalUsedWheelApi) {
                                finalChildren.add(TextDisplay.of("_Wheel animation unavailable. Used local random fallback._"));
                            }
                            finalChildren.add(ActionRow.of(
                                Button.primary("spin:" + authorId, "Spin Again"),
                                Button.secondary("spin_clear:" + authorId + ":" + sourceMessageId, "Clear Entries"),
                                Button.danger("embed_del:" + authorId, "Delete")
                            ));

                            Log.info("SpinButton: attaching animation name=" + finalAttachmentName + " bytes=" + finalAnimationData.length);
                            success.editMessage("")
                                    .useComponentsV2()
                                    .setComponents(Container.of(finalChildren))
                                    .setFiles(FileUpload.fromData(finalAnimationData, finalAttachmentName))
                                    .queue(
                                            ok -> Log.info("SpinButton: animation render update successful messageId=" + m.getId()),
                                            err -> Log.warn("SpinButton: animation render update failed messageId=" + m.getId() + " error=" + err.getMessage())
                                    );
                        },
                        error -> Log.warn("SpinButton: failed to update result message messageId=" + m.getId() + " error=" + error.getMessage())
                );
                
        } catch (Exception e) {
            Log.logStackTrace(e);
            try {
                ctx.getEvent().getHook().sendMessage("An error occurred while spinning the wheel!").setEphemeral(true).queue();
            } catch (Exception hookError) {
                // Fallback if hook is not available
                ctx.getEvent().reply("An error occurred while spinning the wheel!").setEphemeral(true).queue();
            }
        }
    }

    @Override
    public String getName() {
        return "spin";
    }

    @Override
    public boolean canDefer() {
        return false; // We'll defer manually to ensure non-ephemeral
    }
}
