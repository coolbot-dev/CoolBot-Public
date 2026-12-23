package dev.coolbot.bot.api.v1.dataobject;

public class TrackrVictim {
    String name;
    String pfpUrl;
    String org;
    String orgSlug;


    public TrackrVictim(String name, String pfpUrl, String org, String orgSlug) {
        this.name = name;
        this.pfpUrl = pfpUrl;
        this.org = org;
        this.orgSlug = orgSlug;
    }
}
