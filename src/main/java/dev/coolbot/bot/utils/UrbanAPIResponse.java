package dev.coolbot.bot.utils;

import com.google.gson.annotations.SerializedName;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class UrbanAPIResponse {


    List<UrbanDefinition> list;

    public List<UrbanDefinition> getList() {
        return list;
    }

    @Override
    public String toString() {
        return "UrbanAPIResponse{" +
                "list=" + list +
                '}';
    }

    public static class UrbanDefinition{
        private String definition;
        private String permalink;
        @SerializedName("written_on")
        private String writtenOn;
        private String example;
        private String word;

        private String author;


        public MessageEmbed asEmbed(){
            EmbedBuilder builder = EmbedUtils.getBuilder();
            builder.setTitle(word, permalink);
            builder.setDescription(definition + "\n>>> " + example);
            DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
            builder.setTimestamp(ZonedDateTime.parse(writtenOn, f));
            builder.setAuthor(author);

            return builder.build();
        }

        @Override
        public String toString() {
            return "UrbanDefinition{" +
                    "definition='" + definition + '\'' +
                    ", permalink='" + permalink + '\'' +
                    ", writtenOn='" + writtenOn + '\'' +
                    ", example='" + example + '\'' +
                    ", word='" + word + '\'' +
                    ", author='" + author + '\'' +
                    '}';
        }
    }



}
