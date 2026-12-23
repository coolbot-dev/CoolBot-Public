package dev.coolbot.bot.interactions.commands.ai.functions;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public class ConvertTime {

    @JsonPropertyDescription("Unix timestamp, for example, 1708736605000")
    @JsonProperty(required = true)
    public String unixTime;


    public static class TimeResponse {
        public String date;
        public String dateTime;
        public String time;
        public String timeStamp;

        public TimeResponse(String unix) {
            ZonedDateTime utc = ZonedDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(unix)), ZoneId.of("UTC"));
            SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd");
            dateTime = dateFormat.format(unix);

            SimpleDateFormat dateTimeFormat = new SimpleDateFormat("yyyy-MM-dd kk:mm:ss");
            dateTime = dateTimeFormat.format(unix);

            SimpleDateFormat timeFormat = new SimpleDateFormat("kk:mm:ss");
            time = timeFormat.format(unix);

            timeStamp = "<t:" + Long.parseLong(unix) / 1000 + ":R>";

        }
    }


}


