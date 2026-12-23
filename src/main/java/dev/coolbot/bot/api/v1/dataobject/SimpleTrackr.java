package dev.coolbot.bot.api.v1.dataobject;

import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.TrackrPublish;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.Color;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SimpleTrackr {
    private int totalKillsPU;
    private int totalKillsMonthPU;
    private int totalKillsAC;
    private int totalKillsMonthAC;
    private String mostKilledName;
    private Integer mostKilledCount;
    private String mostKilledOrgName;
    private Integer mostKilledOrgCount;



    public SimpleTrackr(List<TrackrKill> kills){
        this(kills, null);
    }

    public SimpleTrackr(List<TrackrKill> kills, List<String> excludedOrgSlugs){
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime monthStart = now.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime monthEnd = now.withDayOfMonth(now.toLocalDate().lengthOfMonth()).withHour(23).withMinute(59).withSecond(59).withNano(999999999);




        Map<String, Integer> orgKills = new HashMap<>();
        Map<String, Integer> playerKills = new HashMap<>();
        for (TrackrKill kill : kills) {
            if(kill.getGamemode().equals("pu")){
                totalKillsPU ++;

                if(kill.getOrg_slug() == null || kill.getOrg_name() == null || kill.getPfp_url() == null){
                    kill = TrackrPublish.getPlayerData(kill);
                }

                LocalDateTime killTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(Integer.parseInt(kill.getTime()) * 1000L), ZoneId.systemDefault());
                if(killTime.isAfter(monthStart) && killTime.isBefore(monthEnd)){
                    totalKillsMonthPU++;
                }

                if(kill.getOrg_slug() != null && kill.getOrg_name() != null){
                    String orgKey = kill.getOrg_name() + ":::" + kill.getOrg_slug();
                    orgKills.putIfAbsent(orgKey, 0);
                    orgKills.put(orgKey, orgKills.get(orgKey) + 1);
                }
                String victim = kill.getVictim();
                if(victim != null){
                    playerKills.putIfAbsent(victim, 0);
                    playerKills.put(victim, playerKills.get(victim) + 1);
                }

            }
            if(kill.getGamemode().equals("ac")){
                totalKillsAC ++;

                LocalDateTime killTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(Integer.parseInt(kill.getTime()) * 1000L), ZoneId.systemDefault());
                if(killTime.isAfter(monthStart) && killTime.isBefore(monthEnd)){
                    totalKillsMonthAC++;
                }
            }
        }

        // Find the most killed player and organization
        Map.Entry<String, Integer> mostKilledEntry = findMaxEntry(playerKills, null);
        if (mostKilledEntry != null) {
            mostKilledName = mostKilledEntry.getKey();
            mostKilledCount = mostKilledEntry.getValue();
        }
        
        Map.Entry<String, Integer> mostKilledOrgEntry = findMaxEntry(orgKills, excludedOrgSlugs);
        if (mostKilledOrgEntry != null) {
            mostKilledOrgName = mostKilledOrgEntry.getKey();
            mostKilledOrgCount = mostKilledOrgEntry.getValue();
        }
    }

    private Map.Entry<String, Integer> findMaxEntry(Map<String, Integer> map, List<String> excludedKeys) {
        if (map.isEmpty()) {
            return null;
        }
        
        return map.entrySet().stream()
                .filter(entry -> {
                    // If no exclusions, include all entries
                    if (excludedKeys == null || excludedKeys.isEmpty()) {
                        return true;
                    }
                    
                    // For org entries (format: "Name:::Slug"), check if name is in exclusion list
                    String key = entry.getKey();
                    if (key.contains(":::")) {
                        String name = key.split(":::", 2)[0];
                        return !excludedKeys.contains(name);
                    }
                    
                    // For non-org entries (players), check if the key itself is excluded
                    return !excludedKeys.contains(key);
                })
                .max(Map.Entry.comparingByValue())
                .orElse(null);
    }

    /**
     * Creates a Discord embed from the trackr data
     * @return MessageEmbed object containing the organized trackr statistics
     */
    public MessageEmbed asEmbed() {
        EmbedBuilder builder = EmbedUtils.getBuilder();
        
        builder.setTitle("Trackr Statistics");
        builder.setColor(new Color(0, 150, 255)); // Blue color for trackr theme
        
        // Add total kills fields
        builder.addField("Total Kills (PU)", String.valueOf(totalKillsPU), true);
        builder.addField("Total Kills (AC)", String.valueOf(totalKillsAC), true);
        builder.addField("", "", true); // Empty field for spacing
        
        // Add monthly kills fields
        builder.addField("Monthly Kills (PU)", String.valueOf(totalKillsMonthPU), true);
        builder.addField("Monthly Kills (AC)", String.valueOf(totalKillsMonthAC), true);
        builder.addField("", "", true); // Empty field for spacing
        
        // Add most killed player and organization
        if (mostKilledName != null && mostKilledCount != null) {
            builder.addField("Most Killed Player", mostKilledName + " (" + mostKilledCount + " kills)", false);
        }
        
        if (mostKilledOrgName != null && mostKilledOrgCount != null) {
            String orgKey = mostKilledOrgName;
            String orgName = orgKey;
            String orgSlug = "";
            
            // Parse the organization key (format: "Name:::Slug")
            if (orgKey.contains(":::")) {
                String[] parts = orgKey.split(":::", 2);
                orgName = parts[0];
                orgSlug = parts[1];
            }
            
            String orgDisplay = orgSlug.isEmpty() ? 
                orgName + " (" + mostKilledOrgCount + " kills)" :
                "[" + orgName + "](https://robertsspaceindustries.com/orgs/" + orgSlug + ") (" + mostKilledOrgCount + " kills)";
            
            builder.addField("Most Killed Organization", orgDisplay, false);
        }
        
        builder.setFooter("Trackr Statistics");
        
        return builder.build();
    }
    
    // Getters for V2 API
    public int getTotalKillsPU() { return totalKillsPU; }
    public int getTotalKillsMonthPU() { return totalKillsMonthPU; }
    public int getTotalKillsAC() { return totalKillsAC; }
    public int getTotalKillsMonthAC() { return totalKillsMonthAC; }
    public String getMostKilledName() { return mostKilledName; }
    public Integer getMostKilledCount() { return mostKilledCount; }
    public String getMostKilledOrgName() { return mostKilledOrgName; }
    public Integer getMostKilledOrgCount() { return mostKilledOrgCount; }
}
