package dev.coolbot.bot.api.realtime;

public interface CollaborationAdapter {

    AccessResult canAccess(String userId, String entityId);

    AccessResult canManage(String userId, String entityId);

    default String normalizeEntityId(String entityId) {
        return entityId;
    }

    final class AccessResult {
        private final boolean ok;
        private final String reason;

        private AccessResult(boolean ok, String reason) {
            this.ok = ok;
            this.reason = reason;
        }

        public boolean isOk() {
            return ok;
        }

        public String getReason() {
            return reason;
        }

        public static AccessResult ok() {
            return new AccessResult(true, null);
        }

        public static AccessResult fail(String reason) {
            return new AccessResult(false, reason);
        }
    }
}
