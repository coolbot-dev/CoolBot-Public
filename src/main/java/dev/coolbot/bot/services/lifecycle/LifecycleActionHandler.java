package dev.coolbot.bot.services.lifecycle;

public interface LifecycleActionHandler {
    String getId();
    boolean supports(LifecycleService.ActionCommand action);
    void execute(LifecycleService.ActionCommand action, LifecycleService.ActionContext context);
}
