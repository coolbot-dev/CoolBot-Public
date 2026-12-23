package dev.coolbot.bot.services;

public record RegisteredTask(String id, String name, String description, Runnable runnable) {
}
