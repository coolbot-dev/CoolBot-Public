package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * Represents a single CCU listing document in the ccu_listings collection.
 * Listings are created as part of an upload and inherit the upload's visibility
 * and pricing policy snapshot.
 */
public class CcuListing {
    /** String representation of the MongoDB ObjectId (_id). */
    public String listingId;
    public String uploadId;
    /** Dashboard user ID of the seller. */
    public String userId;

    // --- Core listing fields (mirrors CcuListing frontend type) ---
    /** Ship-pair identifier (e.g. "aurora-mr-to-600i"). */
    public String id;
    public int count;
    public String from;
    public String to;
    /** null when no insurance is included. */
    public String insurance;
    public double fromMsrp;
    public double toMsrp;
    public double pledge;
    public double saving;
    public String title;

    /** Computed from pricingPolicy at upload time (before any per-listing override). */
    public double purchaseUsd;

    /**
     * Optional fixed price shown to buyers. When set, API {@code purchaseUsd} reflects this value;
     * {@code computedPurchaseUsd} carries the policy-based amount.
     */
    public Double purchaseUsdOverride;

    /** "public" or "server" (copied from the parent upload). */
    public String visibility;
    /** Discord guild IDs (copied from the parent upload). */
    public List<String> serverIds = new ArrayList<>();

    /** Seller display name cached at upload time. */
    public String sellerDisplayName;
    /** Seller avatar URL cached at upload time (may be null). */
    public String sellerAvatarUrl;

    /** Pricing policy snapshot (copied from the parent upload). */
    public CcuPricingPolicy pricingPolicy;

    public long createdAt;
    public long updatedAt;
}
