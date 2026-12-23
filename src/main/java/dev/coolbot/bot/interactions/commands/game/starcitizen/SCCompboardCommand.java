package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.interactions.IntegrationType;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.util.List;
import java.util.Set;

public class SCCompboardCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        EmbedBuilder builder = getCompboardEmbed(ctx.getUserStorage());

        boolean pub = false;
        try{
            pub = ctx.getOptions("public").getAsBoolean();
        } catch (Exception ignored){

        }
        if(pub){
            ctx.respondEmbed(builder.setTitle(ctx.getMember().getEffectiveName() + "'s compboards").build());
            return;
        }


        ctx.getEvent().replyEmbeds(builder.build()).setEphemeral(true)
                .addComponents(ActionRow.of(getBoardButton(1), getBoardButton(2), getBoardButton(3), getBoardButton(4), getBoardButton(5)))
                .addComponents(ActionRow.of(getBoardButton(6), getBoardButton(7), getCZButton("Checkmate"), getCZButton("Orbituary"), getCZButton("Ruin")))
                .addComponents(ActionRow.of(new ButtonImpl("sc_comp_use_set", "Use set", ButtonStyle.DANGER, false, null))).queue();
    }

    private ButtonImpl getBoardButton(int boardNum){
        return new ButtonImpl("sc_comp_add:" + String.valueOf(boardNum), String.valueOf(boardNum), ButtonStyle.SUCCESS, false, null);
    }
    private ButtonImpl getCZButton(String cz){
        return new ButtonImpl("sc_comp_add:" + cz.toLowerCase(), cz, ButtonStyle.SUCCESS, false, null);
    }

    public static EmbedBuilder getCompboardEmbed(UserStorage storage){
        EmbedBuilder builder = EmbedUtils.getBuilder();
        builder.setTitle("Compboards");
        StringBuilder description = new StringBuilder();
        description.append("Board 1: **");
        description.append(storage.getCompboard(1));
        description.append("**\nBoard 2: **");
        description.append(storage.getCompboard(2));
        description.append("**\nBoard 3: **");
        description.append(storage.getCompboard(3));
        description.append("**\nBoard 4: **");
        description.append(storage.getCompboard(4));
        description.append("**\nBoard 5: **");
        description.append(storage.getCompboard(5));
        description.append("**\nBoard 6: **");
        description.append(storage.getCompboard(6));
        description.append("**\nBoard 7: **");
        description.append(storage.getCompboard(7));
        description.append("**");
        builder.setDescription(description);
        return builder;
    }

    @Override
    public String getName() {
        return "compboards";
    }

    @Override
    public String getHelp() {
        return "Manage your compbard inventory";
    }

    @Override
    public Set<IntegrationType> getintegrationTypes() {
        return Set.of(IntegrationType.GUILD_INSTALL, IntegrationType.USER_INSTALL);
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.BOOLEAN, "public", "Send publically?", false));
    }

    @Override
    public String category() {
        return "Star Ctizen";
    }
}
