package dev.coolbot.bot.interactions.commands.trackr;

import java.security.SecureRandom;
import java.util.Base64;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;

public class TrackrAPICommand extends CommandBase{

    @Override
    public void handle(SlashCommandContext ctx) {
        String token = generateNewToken();
        ctx.getUserConfig().setTrackrToken(token).updateSelf();
        ctx.respondE("Your TrackR token has been regenerated, it will only be shown once.\nToken: `" + token + "`\nAPI URL: `https://trackr.tlea.cc`");
    }

    @Override
    public String getName() {
        return "trackr api";
    }

    @Override
    public String category() {
        return "Trackr";
    }

    @Override
    public String getHelp() {
        return "(Re)generate a Trackr API Key\nUsage: /trackr api";
    }


    public static String generateNewToken() {
        SecureRandom secureRandom = new SecureRandom(); //threadsafe
        Base64.Encoder base64Encoder = Base64.getUrlEncoder(); //threadsafe
        byte[] randomBytes = new byte[24];
        secureRandom.nextBytes(randomBytes);
        return base64Encoder.encodeToString(randomBytes);
    }    

}
