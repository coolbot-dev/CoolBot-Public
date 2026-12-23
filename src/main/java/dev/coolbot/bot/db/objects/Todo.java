package dev.coolbot.bot.db.objects;

import java.util.Objects;

/**
 * Represents a single todo item.
 * Stored as part of UserConfig (not a separate DBObject).
 */
public class Todo {
    private String id;
    private String content;
    private boolean completed;
    private long createdAt;
    private String messageLink; // Optional: link to the Discord message if created via context menu

    public Todo() {
        this.id = String.valueOf(System.currentTimeMillis());
        this.createdAt = System.currentTimeMillis();
        this.completed = false;
    }

    public Todo(String content) {
        this();
        this.content = content;
    }

    public Todo(String content, String messageLink) {
        this(content);
        this.messageLink = messageLink;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public boolean isCompleted() {
        return completed;
    }

    public void setCompleted(boolean completed) {
        this.completed = completed;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public String getMessageLink() {
        return messageLink;
    }

    public void setMessageLink(String messageLink) {
        this.messageLink = messageLink;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Todo todo = (Todo) o;
        return Objects.equals(id, todo.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
