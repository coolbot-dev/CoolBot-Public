package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public class Upgrade {
    private String start;
    private String end;
    private String upgrade;
    private String operation;
    private String operationSymbol;
    private String upgradeOperationValue;
    private boolean expired;
    private String eta;
    private String desc;

    public ZonedDateTime getExpiryZoned() {
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(end, f);
    }

    public ZonedDateTime getStartZoned() {
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(start, f);
    }

    public EmbedBuilder getUpgrade() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.addField("Name", upgrade, false);
        eb.addField("Description", desc, false);
        return eb;
    }

    public String getName(){
        return upgrade + " " + operation + " " + operationSymbol + upgradeOperationValue;
    }

}
