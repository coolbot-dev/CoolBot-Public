package dev.coolbot.bot.services;

/**
 * Routes guild AI mention/reply traffic into a scenario that can select prompts/models
 * and keep usage tracking aligned with what the user is actually asking for.
 */
public final class GuildAIRouter {

    public static final class Route {
        private final String intent;
        private final String scenario;
        private final boolean adminChannel;
        private final boolean useAdminPrompt;

        public Route(String intent, String scenario, boolean adminChannel, boolean useAdminPrompt) {
            this.intent = intent;
            this.scenario = scenario;
            this.adminChannel = adminChannel;
            this.useAdminPrompt = useAdminPrompt;
        }

        public String getIntent() {
            return intent;
        }

        public String getScenario() {
            return scenario;
        }

        public boolean isAdminChannel() {
            return adminChannel;
        }

        public boolean useAdminPrompt() {
            return useAdminPrompt;
        }
    }

    public Route routeMentionOrReply(String guildId, String channelId, String userMessage) {
        boolean adminChannel = ChatCompletionExecutor.isChannelInAdminToolsChannels(guildId, channelId);
        String intent = IntentRouter.getIntent(userMessage);

        String scenario = switch (intent) {
            case IntentRouter.INTENT_ANALYTICS -> "analytics";
            case IntentRouter.INTENT_KB_DRAFT -> "kb_draft";
            case IntentRouter.INTENT_SUMMARIZE -> "summarize";
            default -> "mention";
        };

        return new Route(intent, scenario, adminChannel, adminChannel);
    }
}
