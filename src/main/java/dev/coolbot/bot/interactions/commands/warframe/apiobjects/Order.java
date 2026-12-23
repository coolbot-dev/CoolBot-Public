package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

public class Order {
    private String order_type;
    private int quantity;
    private int platinum;
    private User user;
    private int mod_rank;

    public int getPrice() {
        return platinum;
    }

    public void setPrice(int price) {
        this.platinum = price;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public String getOrderType() {
        return order_type;
    }

    public void setOrder_type(String order_type) {
        this.order_type = order_type;
    }

    public String getStatus() {
        return this.user.getStatus();
    }

    public String getIngameName() {
        return user.getIngameName();
    }

    public int getModRank() {
        return mod_rank;
    }

    public String getMessageString(String itemName){
        return "`/w " + getIngameName() + " Hi! I want to buy: \"" + itemName + "\" for " + getPrice() + " platinum.`";
    }

}

class User {
    private String ingame_name;
    private String last_seen;
    private int reputation;
    private String region;
    private String id;
    private String avatar;
    private String status;

    public String getStatus() {
        return status;
    }

    public String getIngameName() {
        return ingame_name;
    }
}
