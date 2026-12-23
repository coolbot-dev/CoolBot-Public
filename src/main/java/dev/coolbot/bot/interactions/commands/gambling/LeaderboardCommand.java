package dev.coolbot.bot.interactions.commands.gambling;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import static com.mongodb.client.model.Filters.exists;

public class LeaderboardCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String type = "balance";
        try {
            type = ctx.getOptions("type").getAsString();
        } catch (Exception e) {
            // Use default
        }
        
        MongoCollection<Document> collection = Bot.database.getCollection("econprofiles");
        List<EconProfile> profiles = new ArrayList<>();
        
        for (Document doc : collection.find(exists("snowflakeID"))) {
            EconProfile profile = GsonUtils.getGson().fromJson(doc.toJson(), EconProfile.class);
            profile.calculateInterest(); // Update interest before sorting
            profiles.add(profile);
        }
        
        List<EconProfile> sorted;
        String title;
        
        switch (type.toLowerCase()) {
            case "networth":
                sorted = profiles.stream()
                    .sorted(Comparator.comparingLong(EconProfile::getNetWorth).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
                title = "Net Worth Leaderboard";
                break;
            case "earned":
                sorted = profiles.stream()
                    .sorted(Comparator.comparingLong(EconProfile::getTotalEarned).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
                title = "Lifetime Earnings Leaderboard";
                break;
            case "spent":
                sorted = profiles.stream()
                    .sorted(Comparator.comparingLong(EconProfile::getTotalSpent).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
                title = "Lifetime Spending Leaderboard";
                break;
            default: // balance
                sorted = profiles.stream()
                    .sorted(Comparator.comparingLong(EconProfile::getBalance).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
                title = "Balance Leaderboard";
                break;
        }
        
        if (sorted.isEmpty()) {
            ctx.respondE("No profiles found.");
            return;
        }
        
        StringBuilder response = new StringBuilder();
        response.append("## ").append(title).append("\n\n");
        
        for (int i = 0; i < sorted.size(); i++) {
            EconProfile profile = sorted.get(i);
            String userId = profile.getSnowflakeID();
            long value;
            
            switch (type.toLowerCase()) {
                case "networth":
                    value = profile.getNetWorth();
                    break;
                case "earned":
                    value = profile.getTotalEarned();
                    break;
                case "spent":
                    value = profile.getTotalSpent();
                    break;
                default:
                    value = profile.getBalance();
                    break;
            }
            
            response.append(String.format("%d. <@%s> - **$%,.2f**\n", i + 1, userId, value / 100.0));
        }
        
        ctx.respondE(response.toString());
    }

    @Override
    public String getName() {
        return "gamble leaderboard";
    }

    @Override
    public String getHelp() {
        return "View top users by balance, net worth, earnings, or spending";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "type", "Leaderboard type", false)
                .addChoice("balance", "balance")
                .addChoice("networth", "networth")
                .addChoice("earned", "earned")
                .addChoice("spent", "spent")
        );
    }
}

