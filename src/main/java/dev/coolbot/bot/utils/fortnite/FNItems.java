package dev.coolbot.bot.utils.fortnite;

public class FNItems {
    private FNItemItem[] items;

    public FNItemItem[] getItems() {
        return items;
    }

    public FNItemItem getItemByName(String name) {
        for (FNItemItem item : getItems()) {
            if (item.getName().equals(name)) {
                return item;
            }
        }
        return new FNItemItem();
    }

    public static class FNItemItem {
        private String id;
        private FNUtilClasses.FNType type;
        private String name;
        private String description;
        private FNUtilClasses.FNRarity rarity;
        private FNUtilClasses.FNImages images;
        private FNUtilClasses.FNSet set;
        private boolean upcoming;

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getDescription() {
            return description;
        }

        public String getRarity() {
            return rarity.getId();
        }

        public boolean isUpcoming() {
            return upcoming;
        }

        @Override
        public String toString() {
            return "FNItemItem{" +
                    "id='" + id + '\'' +
                    ", name='" + name + '\'' +
                    ", description='" + description + '\'' +
                    ", rarity=" + rarity +
                    '}';
        }
    }
}
