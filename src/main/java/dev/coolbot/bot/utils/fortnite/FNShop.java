package dev.coolbot.bot.utils.fortnite;

import com.google.gson.annotations.SerializedName;
import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;


public class FNShop {
    @SerializedName("currentRotation")
    static FNShopRotation currentRotation;
    boolean result;
    @SerializedName("shop")
    private FNShopItem[] items;

    public FNShopItem[] getItems() {
        return items;
    }

    public FNShopItem[] getRoyaleItems(String type) {
        List<FNShopItem> list = new ArrayList<>();

        for (FNShopItem item : items == null ? new FNShopItem[0] : items) {
            if (item.section.category == null) {
                continue;
            }

            if (item.section.category.equals("Royale Originals")) {
                if (type.equals("ALL") || type.equals(item.displayType)) {
                    list.add(item);
                }
            }
        }

        return list.toArray(new FNShopItem[0]);
    }

    public FNShopItem getItemByName(String name) {
        Optional<FNShopItem> first = Arrays.stream(items == null ? new FNShopItem[0] : items).filter(item -> item.displayName.equals(name)).findFirst();
        return first.orElse(null);
    }

    public List<String> getRoyaleItemsNames(String type) {
        List<String> list = new ArrayList<>();

        for (FNShopItem item : items == null ? new FNShopItem[0] : items) {
            if (item.section.category == null) {
                continue;
            }

            if (item.section.category.equals("Royale Originals")) {
                if (type.equals("ALL") || type.equals(item.displayType)) {
                    list.add(item.displayName);
                }
            }
        }
        return list;
    }


    public FNShopItem searchItem(String name) {
        return items[0];
    }


    public static class FNShopItem {
        private String mainId;
        private String displayName;
        private String displayDescription;
        private String displayType;
        private String mainType;
        private String offerId;
        private String firstReleaseDate;
        private String previousReleaseDate;
        private String buyAllowed;
        private FNUtilClasses.FNRarity rarity;
        private FNPrice price;
        private FNGrantedItem[] granted;
        private FNDisplayAssets[] displayAssets;
        private FNSection section;

        public FNDisplayAssets getDisplayAsset() {
            return this.displayAssets[0];
        }

        @Override
        public String toString() {
            String sb = displayName + " - " + " (Type: " + displayType +
                    ", Price: " + price.finalPrice + " vBucks, Rarity: " + rarity.getId() + ")";


            return sb;
        }

        public MessageEmbed toEmbed() {
            EmbedBuilder eb = EmbedUtils.getBuilder();
            Color color = new Color(0, 0, 0);
            switch (rarity.getId()) {
                case "Common" -> color = new Color(255, 255, 255);
                case "Uncommon" -> color = new Color(49, 146, 54);
                case "Rare" -> color = new Color(76, 81, 247);
                case "Epic" -> color = new Color(157, 77, 187);
                case "Legendary" -> color = new Color(243, 175, 25);
            }


            eb.setColor(color);
            eb.setTitle(displayName);
            eb.setImage(displayAssets[0].full_background);
            eb.setThumbnail(displayAssets[0].url);
            eb.setDescription(displayDescription);
            eb.addField("Price", price.finalPrice, true);
            eb.addField("Rarity", rarity.getId(), true);
            StringBuilder contains = new StringBuilder();
            for (FNGrantedItem fnGrantedItem : granted) {
                contains.append(fnGrantedItem.name).append(", ");
            }

            eb.addField("Contains", contains.substring(0, contains.length() - 2), false);

            return eb.build();
        }


        public static class FNPrice {
            private String regularPrice;
            private String finalPrice;
            private String floorPrice;
        }

        public static class FNDisplayAssets {
            private String displayAsset;
            private String materialInstance;
            private String primaryMode;
            private String url;
            private String background;
            private String full_background;

            public String getFull_background() {
                return full_background;
            }
        }

        private static class FNSection {
            private String id;
            private String name;
            private String category;
            private int landingPriority;
        }

        public static class FNGrantedItem {
            private String id;
            private String name;
            private FNUtilClasses.FNType type;
            private FNUtilClasses.FNRarity rarity;
            private FNUtilClasses.FNImages images;
            private String[] gameplayTags;
            private FNUtilClasses.FNSet set;


        }


    }

    public static class FNShopRotation {
        @SerializedName("HeroAcaAll.95")
        private String HeroAcaAll_95;
        @SerializedName("HeroAcaAll.AllMight.99")
        private String HeroAcaAll_AllMight_99;
        @SerializedName("JamTracks.99")
        private String JamTracks_99;
        @SerializedName("Trailblazers.99")
        private String Trailblazers_99;
        @SerializedName("StartYourEngines.Cyclone.99")
        private String StartYourEngines_Cyclone_99;
        @SerializedName("SignatureStyleNewCategory.97")
        private String SignatureStyleNewCategory_97;
        @SerializedName("LEGOMarvel.97")
        private String LEGOMarvel_97;
        @SerializedName("StartYourEngines.Jager619.98")
        private String StartYourEngines_Jager619_98;
        @SerializedName("LEGOMarvel.99")
        private String LEGOMarvel_99;
        @SerializedName("GearForFestival.99")
        private String GearForFestival_99;
        @SerializedName("TheWeeknd.99")
        private String TheWeeknd_99;
        @SerializedName("HeroAcaAll.97")
        private String HeroAcaAll_97;
        @SerializedName("FutureWarB.99")
        private String FutureWarB_99;
        @SerializedName("SignatureStyleNewCategory.98")
        private String SignatureStyleNewCategory_98;
        @SerializedName("JamTracks.97")
        private String JamTracks_97;
        @SerializedName("SignatureStyleNewCategory.CuddleTeam.99")
        private String SignatureStyleNewCategory_CuddleTeam_99;
        @SerializedName("HeroAcaAll.96")
        private String HeroAcaAll_96;
        @SerializedName("JamTracks.98")
        private String JamTracks_98;
        @SerializedName("LEGOMarvel.95")
        private String LEGOMarvel_95;
        @SerializedName("HeroAcaAll.Class1.AHeroes.98")
        private String HeroAcaAll_Class1_AHeroes_98;
        @SerializedName("LEGOMarvel.98")
        private String LEGOMarvel_98;
        @SerializedName("LEGOMarvel.96")
        private String LEGOMarvel_96;
        @SerializedName("Trailblazers.98")
        private String Trailblazers_98;

        public String get() {
            return HeroAcaAll_96;
        }

        private String asISO8601() {
            return get().replace(" ", "T").replace("+00:00", "Z");
        }
    }

}
