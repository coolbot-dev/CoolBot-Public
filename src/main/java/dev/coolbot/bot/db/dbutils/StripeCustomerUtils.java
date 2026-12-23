package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.StripeCustomer;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;

public class StripeCustomerUtils {
    
    public static StripeCustomer findStripeCustomer(String guildId) {
        Document doc = DBUtils.getDBObjectByCollAndID("stripe_customers", guildId);
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), StripeCustomer.class);
        }
        return null;
    }
    
    public static StripeCustomer getOrCreateStripeCustomer(String guildId) {
        StripeCustomer customer = findStripeCustomer(guildId);
        if (customer == null) {
            customer = new StripeCustomer(guildId);
            updateStripeCustomer(customer);
        }
        return customer;
    }
    
    public static void updateStripeCustomer(StripeCustomer customer) {
        DBUtils.updateObjInDB(customer, true);
    }
}
