package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.FileUtils;
import dev.coolbot.bot.utils.audio.AudioUtils;
import net.dv8tion.jda.api.entities.GuildVoiceState;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.utils.FileUpload;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ClipCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
    }

    @Override
    public String getName() {
        return "clip";
    }

    @Override
    public String getHelp() {
        return "If the bot is in the voice channel, saves a clip of the last X seconds, up to 1200\nUsage: /clip <secondsToClip>";
    }

    @Override
    public String category() {
        return "Audio";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "time", "The last [time] seconds to take a clip of", true)
                .setMaxValue(1200)
                .setMinValue(1));
    }
}
