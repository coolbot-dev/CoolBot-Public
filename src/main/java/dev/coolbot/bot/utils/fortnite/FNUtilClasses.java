package dev.coolbot.bot.utils.fortnite;

public class FNUtilClasses {
    public static class FNType {
        private String id;
        private String name;
    }

    public static class FNSet {
        private String id;
        private String name;
        private String partOf;
    }

    public static class FNRarity {
        private String id;
        private String name;

        public String getId() {
            return id;
        }
    }

    public static class FNImages {
        private String icon;
        private String background;
        private String icon_background;
        private String full_background;
    }
}
