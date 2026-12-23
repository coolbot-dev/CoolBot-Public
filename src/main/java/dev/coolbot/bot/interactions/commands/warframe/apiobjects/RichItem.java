package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import com.google.gson.annotations.SerializedName;

import java.util.Arrays;

public class RichItem {
    private String id;

    @SerializedName("items_in_set")
    private ItemFull[] itemsInSet;

    public ItemFull[] getItemsInSet() {
        return itemsInSet;
    }

    public ItemFull getItem(String name) {
        return Arrays.stream(itemsInSet).filter(itemFull -> itemFull.getUrlName().equals(name)).findFirst().orElse(null);
    }

    @Override
    public String toString() {
        return "RichItem{" +
                "id='" + id + '\'' +
                ", itemsInSet=" + Arrays.toString(itemsInSet) +
                '}';
    }

    public static class ItemFull {
        private String id;
        private String url_name;
        private String item_name;
        private String icon;
        private String thumb;
        private String rarity;
        private int mastery_level;
        private int trading_tax;
        private int ducats;
        private ItemDesc en;

        public String getRarity() {
            return rarity;
        }

        public int getMastery_level() {
            return mastery_level;
        }

        public int getTrading_tax() {
            return trading_tax;
        }

        public int getDucats() {
            return ducats;
        }

        public String getUrlName() {
            return url_name;
        }

        public String getItemName() {
            return en.getItemName();
        }

        public String getThumb() {
            return en.getThumb();
        }

        @Override
        public String toString() {
            return "ItemFull{" +
                    "id='" + id + '\'' +
                    ", url_name='" + url_name + '\'' +
                    ", icon='" + icon + '\'' +
                    ", thumb='" + thumb + '\'' +
                    ", rarity='" + rarity + '\'' +
                    ", mastery_level=" + mastery_level +
                    ", trading_tax=" + trading_tax +
                    ", ducats=" + ducats +
                    '}';
        }

        public static class ItemDesc {
            String item_name;
            String wiki_link;
            String thumb;

            public String getItemName() {
                return item_name;
            }

            public String getThumb() {
                return thumb;
            }
        }
    }
}
