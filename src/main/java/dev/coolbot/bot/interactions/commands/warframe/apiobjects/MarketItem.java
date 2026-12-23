package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import java.util.Map;

public class MarketItem {
    Order[] orders;
    Map include;

    public Map getInclude() {
        return include;
    }

    public Order[] getOrders() {
        return orders;
    }

    public OrderStat getOrderStats(boolean onlineOnly) {
        int totalPlat = 0;
        int lowestPlat = Integer.MAX_VALUE;
        int totalOrders = 0;
        String lowestName = "";
        Order bestOrder = null;

        for (Order order : getOrders()) {
            if (order.getOrderType().equalsIgnoreCase("sell")) {
                if (onlineOnly) {
                    if (!order.getStatus().equalsIgnoreCase("offline")) {
                        totalPlat = totalPlat + order.getPrice();
                        totalOrders++;
                        if (order.getPrice() < lowestPlat) {
                            lowestPlat = order.getPrice();
                            bestOrder = order;
                        }
                    }
                } else {
                    totalPlat = totalPlat + order.getPrice();
                    if (order.getPrice() < lowestPlat) {
                        totalOrders++;
                        lowestPlat = order.getPrice();
                        bestOrder = order;
                    }
                }
            }
        }
        return new OrderStat(bestOrder, totalOrders, ((double) totalPlat / totalOrders), onlineOnly);
    }

    public static class OrderStat {
        private final Order order;
        private final int totalOrders;
        private final int lowestPlat;
        private final double averagePlat;
        private final boolean wasOnline;
        private final String lowestSellerName;

        public OrderStat(Order order, int totalOrders, double averagePlat, boolean wasOnline) {
            this.order = order;
            this.totalOrders = totalOrders;
            lowestPlat = order.getPrice();
            this.averagePlat = averagePlat;
            this.wasOnline = wasOnline;
            lowestSellerName = order.getIngameName();
        }

        public int getTotalOrders() {
            return totalOrders;
        }

        public int getLowestPlat() {
            return lowestPlat;
        }

        public double getAveragePlat() {
            return averagePlat;
        }

        public boolean wasOnline() {
            return wasOnline;
        }

        public String getLowestSellerName() {
            return lowestSellerName;
        }

        public Order getOrder() {
            return order;
        }
    }
}
