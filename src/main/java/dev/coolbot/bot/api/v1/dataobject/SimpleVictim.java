package dev.coolbot.bot.api.v1.dataobject;

import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.utils.TrackrPublish;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.apiguardian.api.API;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

public class SimpleVictim {

    private int totalDeathsPU;
    private int totalDeathMonthPU;
    private int totalDeathsAC;
    private int totalDeathsMonthAc;
    private String mostKilledName;
    private Integer mostKilledCount;
    private List<TrackrKill> deaths;
    private HashMap<String, APIMember> killers;


    private String name;
    private String pfpUrl;
    private String org;
    private String orgSlug;


    public SimpleVictim() {
        this.deaths = new ArrayList<>();
    }



    public SimpleVictim add(TrackrKill kill){
        deaths.add(kill);
        process();
        return this;
    }

    public void process(){
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime monthStart = now.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime monthEnd = now.withDayOfMonth(now.toLocalDate().lengthOfMonth()).withHour(23).withMinute(59).withSecond(59).withNano(999999999);

        totalDeathsPU = 0;
        totalDeathMonthPU = 0;
        totalDeathsAC = 0;
        totalDeathsMonthAc = 0;


        Map<String, Integer> playerKills = new HashMap<>();
        for (TrackrKill kill : deaths) {
            if(kill.getGamemode().equals("pu")){
                totalDeathsPU++;

                if(kill.getOrg_slug() == null || kill.getOrg_name() == null || kill.getPfp_url() == null){
                    kill = TrackrPublish.getPlayerData(kill);
                }

                LocalDateTime killTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(Integer.parseInt(kill.getTime()) * 1000L), ZoneId.systemDefault());
                if(killTime.isAfter(monthStart) && killTime.isBefore(monthEnd)){
                    totalDeathMonthPU++;
                }

                String attacker = kill.getUserID();
                if(attacker != null){
                    playerKills.putIfAbsent(attacker, 0);
                    playerKills.put(attacker, playerKills.get(attacker) + 1);
                }

            }
            if(kill.getGamemode().equals("ac")){
                totalDeathsAC++;

                LocalDateTime killTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(Integer.parseInt(kill.getTime()) * 1000L), ZoneId.systemDefault());
                if(killTime.isAfter(monthStart) && killTime.isBefore(monthEnd)){
                    totalDeathsMonthAc++;
                }
            }

            Map.Entry<String, Integer> mostKilledEntry = findMaxEntry(playerKills);
            if (mostKilledEntry != null) {
                mostKilledName = mostKilledEntry.getKey();
                mostKilledCount = mostKilledEntry.getValue();
            }
        }
        TrackrKill first = deaths.getLast();
        this.name = first.getVictim();
        this.pfpUrl = first.getPfp_url();
        try {
            this.org = first.getOrg_name();
            this.orgSlug = first.getOrg_slug();
        } catch (Exception ignored){}
    }

    public SimpleVictim withNullDeaths(){
        this.deaths = null;
        return this;
    }

    public SimpleVictim enriched(Guild guild){
        killers = new HashMap<>();
        for (TrackrKill death : this.deaths) {
            String userID = death.getUserID();
            if(!killers.containsKey(userID)){
                killers.put(userID, new APIMember(guild.getMemberById(userID)));

            }
        }

        return this;
    }


    private Map.Entry<String, Integer> findMaxEntry(Map<String, Integer> map) {
        if (map.isEmpty()) {
            return null;
        }

        return map.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElse(null);
    }
    
    // Getters for V2 API
    public int getTotalDeathsPU() { return totalDeathsPU; }
    public int getTotalDeathMonthPU() { return totalDeathMonthPU; }
    public int getTotalDeathsAC() { return totalDeathsAC; }
    public int getTotalDeathsMonthAc() { return totalDeathsMonthAc; }
    public String getMostKilledName() { return mostKilledName; }
    public Integer getMostKilledCount() { return mostKilledCount; }
    public List<TrackrKill> getDeaths() { return deaths; }


}
