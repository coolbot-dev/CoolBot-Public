package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.migrations.TentativeRoleMembersMigration;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

import java.util.List;

public class MigrateTentativeRolesCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        // Defer reply since migration may take a while
        ctx.getEvent().deferReply(false).queue();
        
        // Run migration in a separate thread to avoid blocking
        new Thread(() -> {
            try {
                ctx.getEvent().getHook().sendMessage("🔄 Starting migration to move members from roles with 'Tentative', 'Maybe', or 'Late' in the name to tentative members in archived rosters...").queue();
                TentativeRoleMembersMigration.runMigration();
                ctx.getEvent().getHook().sendMessage("✅ Migration completed successfully! Check logs for detailed statistics.").queue();
            } catch (Exception e) {
                ctx.getEvent().getHook().sendMessage("❌ Migration failed: " + e.getMessage()).queue();
                dev.coolbot.bot.utils.Log.logStackTrace(e);
            }
        }).start();
    }

    @Override
    public String getName() {
        return "owner migratetentativeroles";
    }

    @Override
    public String getHelp() {
        return "Run migration to move members from roles with 'Tentative', 'Maybe', or 'Late' in the name to tentative members in archived rosters";
    }

    @Override
    public List<net.dv8tion.jda.api.interactions.commands.build.OptionData> getOptions() {
        return List.of(); // No options needed
    }
}

