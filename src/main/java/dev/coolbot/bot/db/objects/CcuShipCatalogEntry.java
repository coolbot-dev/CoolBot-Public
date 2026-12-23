package dev.coolbot.bot.db.objects;

/**
 * Runtime-editable ship entry for CCU validation and destination imagery.
 * Stored in {@code ccu_ship_catalog}; {@code name} matches CCU Game CSV ship strings exactly.
 */
public class CcuShipCatalogEntry {
    /** Display / CSV name (unique), e.g. "Carrack". */
    public String name;
    /** Optional RSI media URL for cards. */
    public String imageUrl;
    /** When true, listings may use this ship as {@code from}. */
    public boolean allowedAsSource = true;
    /** When true, listings may use this ship as {@code to}. */
    public boolean allowedAsTarget = true;
    public long updatedAt;
}
