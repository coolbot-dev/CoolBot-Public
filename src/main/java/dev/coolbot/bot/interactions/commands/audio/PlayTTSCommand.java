package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class PlayTTSCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        VoiceChannel memberChannel = AudioUtils.getMemberVoiceChannel(ctx.getMember());

        ctx.getEvent().deferReply().setEphemeral(true).queue();

        if (memberChannel == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        PlayerManager playerManager = PlayerManager.getInstance();
        PlayerManager.AudioSession session = playerManager.allocateSessionForChannel(ctx.getGuild(), memberChannel);
        if (session == null) {
            ctx.respond(playerManager.getNoAvailableWorkersMessage());
            return;
        }

        String text = "speak:" + (ctx.getOptions("string") != null ? ctx.getOptions("string").getAsString() : "default tts string");
        playerManager.loadAndPlay(text, ctx, session);

        ctx.respond("Done", true);
    }

    @Override
    public String getName() {
        return "playtts";
    }

    @Override
    public String getHelp() {
        return "TTS a string\nUsage: /play string:string";
    }

    @Override
    public String category() {
        return "Audio";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "string", "The thing to say", true));
    }
}
