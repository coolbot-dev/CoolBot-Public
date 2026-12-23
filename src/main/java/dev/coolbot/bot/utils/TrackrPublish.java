package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import javax.sound.midi.Track;
import java.awt.*;
import java.io.IOException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TrackrPublish implements Runnable{

    private TrackrKill kill;
    private String orgName;
    private String orgSlug;
    private String pfpUrl;

    public TrackrPublish(TrackrKill kill){

        this.kill = kill;
    }

    @Override
    public void run() {
        for (Guild guild : Bot.jda.getGuilds()) {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            GuildFeature trackr = guildConfig.getFeature(GuildFeatureType.TRACKR);
            kill = getPlayerData(kill);
            orgName = kill.getOrg_name();
            orgSlug = kill.getOrg_slug();
            pfpUrl = kill.getPfp_url();
            if(trackr.isEnabled()){
                Member member = guild.getMemberById(kill.getUserID());
                if(member != null){
                    if(kill.getGamemode().equals("pu")){
                        String puChannelID = trackr.getOption("pu_channel").getValue();
                        TextChannel puChannel = guild.getTextChannelById(puChannelID);
                        if(puChannel == null) continue;
                        puChannel.sendMessageEmbeds(getEmbed(member)).queue();
                    }
                    if(kill.getGamemode().equals("ac")){
                        String acChannelID = trackr.getOption("ac_channel").getValue();
                        TextChannel acChannel = guild.getTextChannelById(acChannelID);
                        if(acChannel == null) continue;
                        acChannel.sendMessageEmbeds(getEmbed(member)).queue();
                    }
                }

            }
        }

        kill.setPosted(true).updateSelf();
    }


    public static TrackrKill getPlayerData(TrackrKill kill){
        if(kill.isAttemptedSearch()){
            return kill;
        }
        String orgName = null;
        String orgSlug = null;
        String pfpUrl = "https://cdn.robertsspaceindustries.com/static/images/account/avatar_default_big.jpg";
        Pattern orgPattern = Pattern.compile("\\/orgs\\/(?<OrgURL>[A-z0-9]+)\" .*\\>(?<OrgName>.*)<");
        Pattern pfpPattern = Pattern.compile("/media/(.*)\"");

        CloseableHttpClient client = HttpClients.createDefault();
        HttpGet request = new HttpGet(String.format("https://robertsspaceindustries.com/en/citizens/%s", kill.getVictim()));



        CloseableHttpResponse response = null;
        try {
            response = client.execute(request);
        } catch (IOException e) {
            return kill;
        }
        HttpEntity entity = response.getEntity();
        if (response.getStatusLine().getStatusCode() == 200 && entity != null) {
            try {
                String body = EntityUtils.toString(entity);

                Matcher orgMatch = orgPattern.matcher(body);
                Matcher pfpMatch = pfpPattern.matcher(body);
                if(orgMatch.find()){
                    orgName = orgMatch.group("OrgName");
                    orgSlug = orgMatch.group("OrgURL");
                }
                if(pfpMatch.find()){
                    pfpUrl = "https://robertsspaceindustries.com/media/" + pfpMatch.group(1);
                }

            } catch (IOException e) {
            }
        }
        kill.setPfp_url(pfpUrl);
        kill.setOrg_name(orgName);
        kill.setOrg_slug(orgSlug);
        kill.setAttemptedSearch(true);
        kill.updateSelf();
        return kill;
    }



    public MessageEmbed getEmbed(Member member){
        EmbedBuilder builder = EmbedUtils.getBuilder();

        // Use LocalizationService for weapon and vehicle localization
        String weapon = LocalizationService.getWeaponName(kill.getWeapon());
        String victimShip = LocalizationService.getVehicleName(kill.getVictim_ship());
        String loadoutShip = LocalizationService.getVehicleName(kill.getLoadout_ship());

        builder.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
        builder.addField("Time", "<t:" + kill.getTime() + ":R>", false);
        builder.addField("Method", kill.getMethod(), false);
        builder.addField("Killer's ship", loadoutShip, false);
        builder.addField("Killer's weapon", weapon, false);
        builder.addField("Victim's name", "[" + kill.getVictim() + "](" + "https://robertsspaceindustries.com/en/citizens/" + kill.getVictim() + ")", false);
        if(orgSlug != null && orgName != null) builder.addField("Organization", "[" + orgName + "](https://robertsspaceindustries.com/en/orgs/" + orgSlug + ")", false);
        if(kill.getVictim_ship() != null) builder.addField("Victim's ship", victimShip, false);
        if(kill.getLocation() != null) builder.addField("Location", kill.getLocation(), false);
        builder.addField("Enlisted", kill.getEnlisted(), false);
        builder.addField("Gamemode", (kill.getGamemode().equals("pu")) ? "Persistent Universe" : "Arena Commander", false);
        builder.setFooter("Game version: " + kill.getGame_version());
        builder.setThumbnail(pfpUrl);
        builder.setColor(Color.red);
        return builder.build();

    }


}
