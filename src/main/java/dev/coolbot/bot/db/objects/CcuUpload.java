package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * Represents a CCU upload event in the ccu_uploads collection.
 * Each upload corresponds to a CSV file submission and contains
 * visibility settings and a snapshot of the user's pricing policy.
 */
public class CcuUpload {
    /** String representation of the MongoDB ObjectId (_id). */
    public String uploadId;
    /** Dashboard user ID of the uploader. */
    public String userId;
    public String sourceFileName;
    /** "public" or "server" */
    public String visibility;
    /** Discord guild IDs for server-scoped uploads. */
    public List<String> serverIds = new ArrayList<>();
    /** Pricing policy snapshot active at upload time. */
    public CcuPricingPolicy pricingPolicy;
    /** "active" or "archived" */
    public String status = "active";
    public long createdAt;
    public long updatedAt;
}
