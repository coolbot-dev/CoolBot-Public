package dev.coolbot.bot.db.objects;

public class StockTransaction {
    public enum TransactionType {
        BUY,
        SELL
    }

    private String ticker;
    private long sharePrice; // Price per share in cents
    private int quantity; // Positive for buy, negative for sell
    private long transactionDate;
    private TransactionType transactionType;

    public StockTransaction() {
        // Default constructor for Gson
    }

    public StockTransaction(String ticker, long sharePrice, int quantity, long transactionDate, TransactionType transactionType) {
        this.ticker = ticker;
        this.sharePrice = sharePrice;
        this.quantity = quantity;
        this.transactionDate = transactionDate;
        this.transactionType = transactionType;
    }

    public String getTicker() {
        return ticker;
    }

    public void setTicker(String ticker) {
        this.ticker = ticker;
    }

    public long getSharePrice() {
        return sharePrice;
    }

    public void setSharePrice(long sharePrice) {
        this.sharePrice = sharePrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public long getTransactionDate() {
        return transactionDate;
    }

    public void setTransactionDate(long transactionDate) {
        this.transactionDate = transactionDate;
    }

    public TransactionType getTransactionType() {
        return transactionType;
    }

    public void setTransactionType(TransactionType transactionType) {
        this.transactionType = transactionType;
    }

    public long getTotalValue() {
        return sharePrice * Math.abs(quantity);
    }
}


