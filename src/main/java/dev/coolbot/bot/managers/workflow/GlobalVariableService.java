package dev.coolbot.bot.managers.workflow;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GlobalVariable;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import org.bson.Document;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Service for managing global variables.
 */
public class GlobalVariableService {
    
    private static final String VARIABLES_COLLECTION = "global_variables";
    private static final Gson gson = GsonUtils.getGson();
    
    /**
     * Gets all global variables for a guild.
     */
    public List<GlobalVariable> getGlobalVariablesByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("guildId", guildId))
                .into(new ArrayList<>());
        
        List<GlobalVariable> variables = new ArrayList<>();
        for (Document doc : docs) {
            variables.add(gson.fromJson(doc.toJson(), GlobalVariable.class));
        }
        
        return variables;
    }
    
    /**
     * Loads global variables for a guild into a map for template context.
     * Also includes managed system variables (read-only bot/guild state).
     */
    public Map<String, Object> loadGlobalVariablesMap(String guildId) {
        List<GlobalVariable> variables = getGlobalVariablesByGuild(guildId);
        Map<String, Object> map = new HashMap<>();
        
        // Add user-defined global variables
        for (GlobalVariable variable : variables) {
            map.put(variable.getName(), variable.getValue());
        }
        
        // Add managed system variables (read-only bot/guild state)
        ManagedSystemVariablesService managedService = new ManagedSystemVariablesService();
        Guild guild = null;
        if (Bot.jda != null) {
            guild = Bot.jda.getGuildById(guildId);
        }
        Map<String, Object> managedVars = managedService.buildManagedVariables(guildId, guild);
        
        // Prefix managed variables with "sys_" to avoid conflicts with user variables
        for (Map.Entry<String, Object> entry : managedVars.entrySet()) {
            map.put("sys_" + entry.getKey(), entry.getValue());
        }
        
        return map;
    }
    
    /**
     * Gets a global variable by name and guild ID.
     */
    public GlobalVariable getGlobalVariable(String guildId, String name) {
        MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
        Document doc = collection.find(Filters.and(
                Filters.eq("guildId", guildId),
                Filters.eq("name", name)
        )).first();
        
        if (doc == null) {
            return null;
        }
        
        return gson.fromJson(doc.toJson(), GlobalVariable.class);
    }
    
    /**
     * Saves or updates a global variable in the database.
     * If the variable exists (by guild ID and name), it updates it.
     * Otherwise, it creates a new one.
     * 
     * @param guildId The guild ID
     * @param name The variable name
     * @param value The variable value
     * @param createdBy The user ID who created/updated it (can be null for scheduled workflows)
     * @return The saved GlobalVariable
     */
    public GlobalVariable saveOrUpdateGlobalVariable(String guildId, String name, Object value, String createdBy) {
        GlobalVariable existing = getGlobalVariable(guildId, name);
        
        if (existing != null) {
            // Update existing variable
            existing.setValue(value);
            existing.updateTimestamp();
            existing.updateSelf();
            return existing;
        } else {
            // Create new variable
            GlobalVariable newVariable = new GlobalVariable(guildId, name, value, createdBy != null ? createdBy : "0");
            newVariable.updateSelf();
            return newVariable;
        }
    }
}


