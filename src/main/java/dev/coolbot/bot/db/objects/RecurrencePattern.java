package dev.coolbot.bot.db.objects;

public class RecurrencePattern {
    private int dayOfWeek; // 0 = Sunday, 1 = Monday, ..., 6 = Saturday
    private int hour; // Hour in UTC 24h format (0-23)
    private int minute; // Minute (0-59)
    private Long endDate; // Unix timestamp (null = no end date)
    private boolean enabled;

    public RecurrencePattern() {
        this.dayOfWeek = 0; // Sunday
        this.hour = 0;
        this.minute = 30; // 12:30 AM UTC
        this.endDate = null;
        this.enabled = true;
    }

    public int getDayOfWeek() {
        return dayOfWeek;
    }

    public void setDayOfWeek(int dayOfWeek) {
        this.dayOfWeek = dayOfWeek;
    }

    public int getHour() {
        return hour;
    }

    public void setHour(int hour) {
        this.hour = hour;
    }

    public int getMinute() {
        return minute;
    }

    public void setMinute(int minute) {
        this.minute = minute;
    }

    public Long getEndDate() {
        return endDate;
    }

    public void setEndDate(Long endDate) {
        this.endDate = endDate;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}

