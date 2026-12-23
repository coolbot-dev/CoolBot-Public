package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.managers.workflow.*;
import dev.coolbot.bot.services.coordination.CoordinationService;
import java.util.*;

public final class CoordinationWorkflowBlocks {
    private CoordinationWorkflowBlocks() {}
    public static void register(WorkflowBlockRegistry registry){
        registry.registerBlock("voice_coordination",CoordinationWorkflowBlocks::execute,new WorkflowBlockDefinition("voice_coordination","voice_coordination","Voice coordination","Actions","Start, stop or check a saved relay or roster voice setup.","#8b9d8b",List.of(
            new WorkflowBlockDefinition.BlockInput("action","string","Action","Choose an operation.",true,"status",List.of(new WorkflowBlockDefinition.Option("Start","start"),new WorkflowBlockDefinition.Option("Stop","stop"),new WorkflowBlockDefinition.Option("Status","status"),new WorkflowBlockDefinition.Option("Check capacity","check"))).withEditorKind("select"),
            new WorkflowBlockDefinition.BlockInput("relayId","template","Relay ID","Standalone relay ID; omit when using a roster.",false).withAllowTemplate(true),
            new WorkflowBlockDefinition.BlockInput("rosterId","template","Roster ID","Roster occurrence ID.",false).withAllowTemplate(true)
        ),List.of(new WorkflowBlockDefinition.BlockOutput("result","object","Result"),new WorkflowBlockDefinition.BlockOutput("next","flow","Next"))));
    }
    private static Map<String,Object> execute(Map<String,Object> data,WorkflowExecutionContext context){
        String rosterId=WorkflowBlockUtils.renderString(data,"rosterId",context,"");String relay=WorkflowBlockUtils.renderString(data,"relayId",context,"");String action=WorkflowBlockUtils.renderString(data,"action",context,"status");
        if(rosterId.isBlank()==relay.isBlank())throw new IllegalArgumentException("Choose exactly one roster or relay.");
        Roster roster=rosterId.isBlank()?null:DBUtils.findRosterByID(rosterId).orElseThrow(()->new IllegalArgumentException("Roster not found."));
        var guild=context.getGuild();if(guild==null)throw new IllegalArgumentException("Voice coordination needs a guild.");
        var actor=guild.getMemberById(context.getWorkflow().getCreatedBy());CoordinationService.authorize(actor,roster);
        if(roster!=null&&!guild.getId().equals(roster.getGuildID()))throw new SecurityException("Roster belongs to another guild.");
        if(context.isDryRun()){context.addSideEffectPreview("voice_coordination",Map.of("action",action,"rosterId",rosterId,"relayId",relay));return Map.of("next",true,"result",Map.of("preview",true));}
        var service=CoordinationService.INSTANCE;String id=roster==null?relay:"roster-"+roster.getSnowflakeID();
        Object result=switch(action){case "start", "stop"->{String receipt=context.getExecutionLog()==null?java.util.UUID.randomUUID().toString():context.getExecutionLog().getSnowflakeID()+"_"+context.getCurrentNodeId();yield service.operate(guild.getId(),id,actor,roster,action,receipt,null);}case "check"->service.capacity(guild);case "status"->service.snapshot(guild.getId(),id);default->throw new IllegalArgumentException("Unknown voice action.");};
        return Map.of("next",true,"result",result);
    }
}
