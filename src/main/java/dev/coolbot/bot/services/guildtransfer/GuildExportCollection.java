package dev.coolbot.bot.services.guildtransfer;

import org.bson.conversions.Bson;

import java.util.function.Function;

/**
 * One Mongo collection entry in a full guild export.
 *
 * @param collectionName Mongo collection name
 * @param idField        document field used for upsert on import (e.g. snowflakeID, id, gameID)
 * @param filterSupplier builds a Mongo filter for the guild; return null to skip collection
 */
public record GuildExportCollection(
        String collectionName,
        String idField,
        Function<GuildExportContext, Bson> filterSupplier
) {
    public GuildExportCollection(String collectionName, Function<GuildExportContext, Bson> filterSupplier) {
        this(collectionName, "snowflakeID", filterSupplier);
    }
}
