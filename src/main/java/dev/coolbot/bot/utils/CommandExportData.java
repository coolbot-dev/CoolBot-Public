package dev.coolbot.bot.utils;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

public class CommandExportData {
    private final List<OptionExportData> options;
    private final String name;
    private final String help;
    private final String category;

    public CommandExportData(CommandBase command) {
        name = command.getName();
        String tmpHelp = command.getHelp();
        if (tmpHelp.contains("Usage:")) {
            help = tmpHelp.substring(0, tmpHelp.indexOf("Usage:"));
        } else {
            help = command.getHelp();
        }
        category = command.category();
        List<OptionExportData> tempOptions = new ArrayList<>();
        command.getOptions().forEach(option -> tempOptions.add(new OptionExportData(option)));
        if (tempOptions.isEmpty()) {
            options = new ArrayList<>();
        } else {
            options = tempOptions;
        }
    }

    static class OptionExportData {
        String name;
        String type;
        String description;

        OptionExportData(OptionData data) {
            name = data.getName();
            type = data.getType().toString();
            description = data.getDescription();

        }

    }

    public static class CategoryExportData {
        String catname;
        List<CommandExportData> commands;

        public CategoryExportData(String category) {
            this.catname = category;
            this.commands = new ArrayList<>();
        }

        public CategoryExportData addCommand(CommandExportData commandData) {
            commands.add(commandData);
            return this;
        }
    }
}



