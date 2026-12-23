package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class EconProfile extends DBObject {
    // All currency values stored in cents for decimal precision
    private long balance = 100000; // $1,000.00 in cents
    private long totalEarned = 0;
    private long totalSpent = 0;
    private long loanAmount = 0;
    private long loanInterest = 0;
    private long lastLoanDate = 0;
    private long lastDailyClaim = 0;
    private long lastRob = 0;
    private long lastWork = 0;
    private int loanCount = 0;
    private String defaultFeedServer = null;
    private List<StockTransaction> stockTransactions = new ArrayList<>();

    public EconProfile(String userID) {
        super(userID);
    }

    public long getBalance() {
        return balance;
    }

    public EconProfile setBalance(long balance) {
        this.balance = balance;
        return this;
    }

    public EconProfile addBalance(long amount) {
        this.balance += amount;
        if (amount > 0) {
            this.totalEarned += amount;
        } else if (amount < 0) {
            this.totalSpent += Math.abs(amount);
        }
        return this;
    }

    public EconProfile subtractBalance(long amount) {
        this.balance -= amount;
        this.totalSpent += amount;
        return this;
    }

    public boolean hasBalance(long amount) {
        return this.balance >= amount;
    }

    public long getNetWorth() {
        // Base net worth: balance minus loans
        long baseNetWorth = balance - loanAmount - loanInterest;
        
        // Add portfolio value if we have stock transactions
        // Note: This requires API calls, so it's calculated separately when needed
        // For now, we return base net worth. Portfolio value should be calculated
        // separately using getPortfolioValue() and added when displaying
        return baseNetWorth;
    }
    
    public long getNetWorthWithPortfolio(long portfolioValue) {
        return balance - loanAmount - loanInterest + portfolioValue;
    }

    public long getTotalEarned() {
        return totalEarned;
    }

    public EconProfile setTotalEarned(long totalEarned) {
        this.totalEarned = totalEarned;
        return this;
    }

    public long getTotalSpent() {
        return totalSpent;
    }

    public EconProfile setTotalSpent(long totalSpent) {
        this.totalSpent = totalSpent;
        return this;
    }

    public long getLoanAmount() {
        return loanAmount;
    }

    public EconProfile setLoanAmount(long loanAmount) {
        this.loanAmount = loanAmount;
        return this;
    }

    public long getLoanInterest() {
        return loanInterest;
    }

    public EconProfile setLoanInterest(long loanInterest) {
        this.loanInterest = loanInterest;
        return this;
    }

    public long getLastLoanDate() {
        return lastLoanDate;
    }

    public EconProfile setLastLoanDate(long lastLoanDate) {
        this.lastLoanDate = lastLoanDate;
        return this;
    }

    public long getLastDailyClaim() {
        return lastDailyClaim;
    }

    public EconProfile setLastDailyClaim(long lastDailyClaim) {
        this.lastDailyClaim = lastDailyClaim;
        return this;
    }

    public long getLastRob() {
        return lastRob;
    }

    public EconProfile setLastRob(long lastRob) {
        this.lastRob = lastRob;
        return this;
    }

    public long getLastWork() {
        return lastWork;
    }

    public EconProfile setLastWork(long lastWork) {
        this.lastWork = lastWork;
        return this;
    }

    public int getLoanCount() {
        return loanCount;
    }

    public EconProfile setLoanCount(int loanCount) {
        this.loanCount = loanCount;
        return this;
    }

    public String getDefaultFeedServer() {
        return defaultFeedServer;
    }

    public EconProfile setDefaultFeedServer(String defaultFeedServer) {
        this.defaultFeedServer = defaultFeedServer;
        return this;
    }

    public boolean hasLoan() {
        return loanAmount > 0 || loanInterest > 0;
    }

    public boolean isInDebt() {
        return balance < 0 || hasLoan();
    }

    public long getAvailableLoanLimit() {
        long baseLimit = 10000;
        long earningsLimit = totalEarned * 2;
        return Math.max(baseLimit, earningsLimit);
    }

    public boolean canTakeLoan(long amount) {
        if (hasLoan()) {
            return false; // Must repay existing loan first
        }
        return amount <= getAvailableLoanLimit();
    }

    public EconProfile takeLoan(long amount, double interestRate) {
        this.balance += amount;
        this.loanAmount += amount;
        this.lastLoanDate = System.currentTimeMillis();
        this.loanCount++;
        return this;
    }

    public EconProfile repayLoan(long amount) {
        long totalOwed = loanAmount + loanInterest;
        if (amount >= totalOwed) {
            // Full repayment
            this.balance -= totalOwed;
            this.loanAmount = 0;
            this.loanInterest = 0;
        } else {
            // Partial repayment - proportional reduction
            double ratio = (double) amount / totalOwed;
            long principalPaid = (long) (loanAmount * ratio);
            long interestPaid = (long) (loanInterest * ratio);
            this.balance -= amount;
            this.loanAmount -= principalPaid;
            this.loanInterest -= interestPaid;
        }
        this.lastLoanDate = System.currentTimeMillis();
        return this;
    }

    public void calculateInterest() {
        if (!hasLoan()) {
            return;
        }

        long currentTime = System.currentTimeMillis();
        long daysElapsed = (currentTime - lastLoanDate) / (1000 * 60 * 60 * 24);
        
        if (daysElapsed <= 0) {
            return;
        }

        // Determine interest rate based on loan amount
        double interestRate;
        long totalLoan = loanAmount + loanInterest;
        if (totalLoan < 1000) {
            interestRate = 0.05; // 5% daily
        } else if (totalLoan < 5000) {
            interestRate = 0.07; // 7% daily
        } else {
            interestRate = 0.10; // 10% daily
        }

        // Compound interest calculation
        for (int i = 0; i < daysElapsed; i++) {
            long interest = (long) ((loanAmount + loanInterest) * interestRate);
            this.loanInterest += interest;
        }

        this.lastLoanDate = currentTime;
    }
    
    // Stock portfolio methods
    
    public List<StockTransaction> getStockTransactions() {
        if (stockTransactions == null) {
            stockTransactions = new ArrayList<>();
        }
        return stockTransactions;
    }
    
    public void setStockTransactions(List<StockTransaction> stockTransactions) {
        this.stockTransactions = stockTransactions;
    }
    
    public EconProfile addStockTransaction(StockTransaction transaction) {
        if (stockTransactions == null) {
            stockTransactions = new ArrayList<>();
        }
        stockTransactions.add(transaction);
        return this;
    }
    
    /**
     * Calculates current stock holdings from transaction history.
     * @return Map of ticker to net quantity (positive = owned, negative = short)
     */
    public Map<String, Integer> getStockHoldings() {
        Map<String, Integer> holdings = new HashMap<>();
        
        if (stockTransactions == null || stockTransactions.isEmpty()) {
            return holdings;
        }
        
        for (StockTransaction transaction : stockTransactions) {
            String ticker = transaction.getTicker().toUpperCase();
            int quantity = transaction.getQuantity();
            
            holdings.put(ticker, holdings.getOrDefault(ticker, 0) + quantity);
        }
        
        // Remove zero holdings
        holdings.entrySet().removeIf(entry -> entry.getValue() == 0);
        
        return holdings;
    }
    
    /**
     * Gets the total quantity of shares owned for a specific ticker.
     * @param ticker Stock symbol
     * @return Number of shares owned (0 if none)
     */
    public int getSharesOwned(String ticker) {
        return getStockHoldings().getOrDefault(ticker.toUpperCase(), 0);
    }
    
    /**
     * Calculates average buy price for a ticker using FIFO (First In First Out).
     * Only counts shares that are currently held (not sold).
     * @param ticker Stock symbol
     * @return Average buy price in cents, or 0 if no shares are currently held
     */
    public long getAverageBuyPrice(String ticker) {
        if (stockTransactions == null || stockTransactions.isEmpty()) {
            return 0;
        }
        
        String upperTicker = ticker.toUpperCase();
        
        // Get current holdings to see how many shares we actually own
        int currentQuantity = getSharesOwned(upperTicker);
        if (currentQuantity <= 0) {
            return 0;
        }
        
        // Use FIFO to determine which shares are currently held
        // Create a list of buy transactions sorted by date
        List<StockTransaction> buyTransactions = new ArrayList<>();
        for (StockTransaction transaction : stockTransactions) {
            if (transaction.getTicker().equalsIgnoreCase(upperTicker) 
                && transaction.getTransactionType() == StockTransaction.TransactionType.BUY) {
                buyTransactions.add(transaction);
            }
        }
        
        // Sort by transaction date (oldest first for FIFO)
        buyTransactions.sort((a, b) -> Long.compare(
            a.getTransactionDate(), 
            b.getTransactionDate()
        ));
        
        // Track shares available to sell (FIFO queue)
        List<ShareLot> shareLots = new ArrayList<>();
        
        // Process all transactions in chronological order
        List<StockTransaction> allTickerTransactions = new ArrayList<>();
        for (StockTransaction transaction : stockTransactions) {
            if (transaction.getTicker().equalsIgnoreCase(upperTicker)) {
                allTickerTransactions.add(transaction);
            }
        }
        allTickerTransactions.sort((a, b) -> Long.compare(
            a.getTransactionDate(), 
            b.getTransactionDate()
        ));
        
        // Process transactions to build FIFO queue of currently held shares
        for (StockTransaction transaction : allTickerTransactions) {
            if (transaction.getTransactionType() == StockTransaction.TransactionType.BUY) {
                // Add shares to the queue
                shareLots.add(new ShareLot(transaction.getQuantity(), transaction.getSharePrice()));
            } else if (transaction.getTransactionType() == StockTransaction.TransactionType.SELL) {
                // Remove shares from the queue (FIFO)
                int sharesToSell = Math.abs(transaction.getQuantity());
                while (sharesToSell > 0 && !shareLots.isEmpty()) {
                    ShareLot lot = shareLots.get(0);
                    if (lot.quantity <= sharesToSell) {
                        sharesToSell -= lot.quantity;
                        shareLots.remove(0);
                    } else {
                        lot.quantity -= sharesToSell;
                        sharesToSell = 0;
                    }
                }
            }
        }
        
        // Calculate average buy price from remaining shares in FIFO queue
        if (shareLots.isEmpty()) {
            return 0;
        }
        
        long totalCost = 0;
        int totalShares = 0;
        for (ShareLot lot : shareLots) {
            totalCost += lot.price * lot.quantity;
            totalShares += lot.quantity;
        }
        
        if (totalShares == 0) {
            return 0;
        }
        
        return totalCost / totalShares;
    }
    
    /**
     * Helper class to track share lots for FIFO calculation
     */
    private static class ShareLot {
        int quantity;
        long price;
        
        ShareLot(int quantity, long price) {
            this.quantity = quantity;
            this.price = price;
        }
    }
    
    /**
     * Calculates capital gains tax for selling shares using FIFO (First In First Out).
     * Short-term capital gains (< 3 days): 15% tax
     * Long-term capital gains (>= 3 days): 5% tax
     * 
     * @param ticker Stock symbol
     * @param quantity Number of shares being sold
     * @param salePrice Price per share at sale time (in cents)
     * @return Capital gains tax amount in cents
     */
    public long calculateCapitalGainsTax(String ticker, int quantity, long salePrice) {
        if (stockTransactions == null || stockTransactions.isEmpty()) {
            return 0;
        }
        
        String upperTicker = ticker.toUpperCase();
        long totalTax = 0;
        
        // Build list of buy transactions (FIFO - oldest first)
        List<StockTransaction> buyTransactions = new ArrayList<>();
        for (StockTransaction transaction : stockTransactions) {
            if (transaction.getTicker().equalsIgnoreCase(upperTicker) 
                && transaction.getTransactionType() == StockTransaction.TransactionType.BUY) {
                buyTransactions.add(transaction);
            }
        }
        
        // Sort by transaction date (oldest first) for FIFO
        buyTransactions.sort((a, b) -> Long.compare(a.getTransactionDate(), b.getTransactionDate()));
        
        // Calculate available shares (accounting for previous sells)
        Map<StockTransaction, Integer> availableShares = new HashMap<>();
        for (StockTransaction buy : buyTransactions) {
            int available = buy.getQuantity();
            // Subtract any sells that happened after this buy
            for (StockTransaction transaction : stockTransactions) {
                if (transaction.getTicker().equalsIgnoreCase(upperTicker)
                    && transaction.getTransactionType() == StockTransaction.TransactionType.SELL
                    && transaction.getTransactionDate() > buy.getTransactionDate()) {
                    // This sell happened after this buy, so it might have consumed some of these shares
                    // We need to track which shares were sold - for simplicity, we'll use a running total
                    // This is a simplified approach - in reality we'd need more complex tracking
                }
            }
            availableShares.put(buy, available);
        }
        
        // Recalculate available shares by processing all transactions in order
        availableShares.clear();
        for (StockTransaction buy : buyTransactions) {
            availableShares.put(buy, buy.getQuantity());
        }
        
        // Process sells in chronological order to determine which buys they consumed
        List<StockTransaction> allTransactions = new ArrayList<>(stockTransactions);
        allTransactions.sort((a, b) -> Long.compare(a.getTransactionDate(), b.getTransactionDate()));
        
        for (StockTransaction transaction : allTransactions) {
            if (transaction.getTicker().equalsIgnoreCase(upperTicker)
                && transaction.getTransactionType() == StockTransaction.TransactionType.SELL) {
                int sellQuantity = Math.abs(transaction.getQuantity());
                // Consume from oldest buys first (FIFO)
                for (StockTransaction buy : buyTransactions) {
                    if (sellQuantity <= 0) break;
                    int available = availableShares.get(buy);
                    int consumed = Math.min(available, sellQuantity);
                    availableShares.put(buy, available - consumed);
                    sellQuantity -= consumed;
                }
            }
        }
        
        // Now calculate tax for the current sale using FIFO
        long saleTime = System.currentTimeMillis();
        int sharesToSell = quantity;
        
        for (StockTransaction buy : buyTransactions) {
            if (sharesToSell <= 0) break;
            
            int available = availableShares.get(buy);
            if (available <= 0) continue;
            
            int sharesFromThisLot = Math.min(available, sharesToSell);
            long buyPrice = buy.getSharePrice();
            long buyTime = buy.getTransactionDate();
            
            // Calculate holding period in days
            long holdingPeriodMs = saleTime - buyTime;
            long holdingPeriodDays = holdingPeriodMs / (1000 * 60 * 60 * 24);
            
            // Calculate gain per share
            long gainPerShare = salePrice - buyPrice;
            long totalGain = gainPerShare * sharesFromThisLot;
            
            // Apply tax based on holding period
            double taxRate;
            if (holdingPeriodDays < 3) {
                taxRate = 0.15; // 15% short-term capital gains tax
            } else {
                taxRate = 0.05; // 5% long-term capital gains tax
            }
            
            // Only tax gains, not losses (no tax on losses)
            if (totalGain > 0) {
                long tax = (long) (totalGain * taxRate);
                totalTax += tax;
            }
            
            sharesToSell -= sharesFromThisLot;
        }
        
        return totalTax;
    }
}


