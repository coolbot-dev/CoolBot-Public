package dev.coolbot.bot.utils;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import static dev.coolbot.bot.utils.Log.log;
import static dev.coolbot.bot.utils.LogLevel.ERROR;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for fetching stock prices from Finnhub API with caching.
 */
public class StockApiService {
    private static StockApiService instance;
    private static final String FINNHUB_BASE_URL = "https://finnhub.io/api/v1/quote";
    private static final long CACHE_TTL_MS = 300_000; // 5 minutes
    
    private final ConcurrentHashMap<String, CachedQuote> cache = new ConcurrentHashMap<>();
    
    private StockApiService() {
    }
    
    public static StockApiService getInstance() {
        if (instance == null) {
            synchronized (StockApiService.class) {
                if (instance == null) {
                    instance = new StockApiService();
                }
            }
        }
        return instance;
    }
    
    /**
     * Gets the current price for a stock ticker.
     * @param ticker Stock symbol (e.g., "AAPL")
     * @return Current price in cents, or -1 if error
     */
    public long getCurrentPrice(String ticker) throws IOException {
        QuoteData quote = getQuote(ticker);
        return quote != null ? quote.currentPrice : -1;
    }
    
    /**
     * Gets full quote data for a stock ticker.
     * @param ticker Stock symbol (e.g., "AAPL")
     * @return QuoteData object with price information, or null if error
     */
    public QuoteData getQuote(String ticker) throws IOException {
        if (ticker == null || ticker.trim().isEmpty()) {
            throw new IllegalArgumentException("Ticker cannot be null or empty");
        }
        
        String upperTicker = ticker.toUpperCase().trim();
        
        // Check cache first
        CachedQuote cached = cache.get(upperTicker);
        if (cached != null && (System.currentTimeMillis() - cached.timestamp) < CACHE_TTL_MS) {
            return cached.quoteData;
        }
        
        // Fetch from API
        String apiKey = Bot.config.getFinnhubAPIKey();
        if (apiKey == null || apiKey.isEmpty() || apiKey.equals("FINNHUB_API_KEY_HERE")) {
            throw new IOException("Finnhub API key not configured. Please set FINNHUB_API_KEY in bot configuration.");
        }
        
        String url = FINNHUB_BASE_URL + "?symbol=" + upperTicker + "&token=" + apiKey;
        
        try {
            HttpUtils.ApiResponse response = HttpUtils.makeRequest(url, "GET", null, null, 10);
            
            if (!response.isSuccess()) {
                log(ERROR, "Failed to fetch stock quote for " + upperTicker + ": HTTP " + response.getStatusCode());
                return null;
            }
            
            String responseBody = response.getResponseBody();
            if (responseBody == null || responseBody.trim().isEmpty()) {
                log(ERROR, "Empty response from Finnhub API for " + upperTicker);
                return null;
            }
            
            // Parse JSON response
            JsonObject json = JsonParser.parseString(responseBody).getAsJsonObject();
            
            // Check for error in response
            if (json.has("error")) {
                String error = json.get("error").getAsString();
                log(ERROR, "Finnhub API error for " + upperTicker + ": " + error);
                return null;
            }
            
            // Extract quote data
            // Finnhub response: {"c": current price, "d": change, "dp": percent change, "h": high, "l": low, "o": open, "pc": previous close, "t": timestamp}
            if (!json.has("c")) {
                log(ERROR, "Invalid response format from Finnhub API for " + upperTicker);
                return null;
            }
            
            double currentPrice = json.get("c").getAsDouble();
            double change = json.has("d") ? json.get("d").getAsDouble() : 0.0;
            double percentChange = json.has("dp") ? json.get("dp").getAsDouble() : 0.0;
            double high = json.has("h") ? json.get("h").getAsDouble() : 0.0;
            double low = json.has("l") ? json.get("l").getAsDouble() : 0.0;
            double open = json.has("o") ? json.get("o").getAsDouble() : 0.0;
            double previousClose = json.has("pc") ? json.get("pc").getAsDouble() : 0.0;
            long timestamp = json.has("t") ? json.get("t").getAsLong() : 0;
            
            // Convert price to cents (long)
            long priceInCents = Math.round(currentPrice * 100);
            
            QuoteData quoteData = new QuoteData(
                priceInCents,
                change,
                percentChange,
                high,
                low,
                open,
                previousClose,
                timestamp
            );
            
            // Cache the result
            cache.put(upperTicker, new CachedQuote(quoteData, System.currentTimeMillis()));
            
            return quoteData;
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            throw new IOException("Failed to fetch stock quote for " + upperTicker + ": " + e.getMessage(), e);
        }
    }
    
    /**
     * Clears the cache for a specific ticker or all tickers if null.
     */
    public void clearCache(String ticker) {
        if (ticker == null) {
            cache.clear();
        } else {
            cache.remove(ticker.toUpperCase());
        }
    }
    
    /**
     * Data class for stock quote information.
     */
    public static class QuoteData {
        public final long currentPrice; // in cents
        public final double change;
        public final double percentChange;
        public final double high;
        public final double low;
        public final double open;
        public final double previousClose;
        public final long timestamp;
        
        public QuoteData(long currentPrice, double change, double percentChange, 
                        double high, double low, double open, double previousClose, long timestamp) {
            this.currentPrice = currentPrice;
            this.change = change;
            this.percentChange = percentChange;
            this.high = high;
            this.low = low;
            this.open = open;
            this.previousClose = previousClose;
            this.timestamp = timestamp;
        }
        
        public double getCurrentPriceAsDouble() {
            return currentPrice / 100.0;
        }
    }
    
    /**
     * Cache entry with timestamp.
     */
    private static class CachedQuote {
        final QuoteData quoteData;
        final long timestamp;
        
        CachedQuote(QuoteData quoteData, long timestamp) {
            this.quoteData = quoteData;
            this.timestamp = timestamp;
        }
    }
}

