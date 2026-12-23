package dev.coolbot.bot.utils.spotify;

import com.google.gson.annotations.Expose;
import dev.coolbot.bot.db.objects.SpotifySong;
import org.jetbrains.annotations.NotNull;
import se.michaelthelin.spotify.model_objects.specification.ArtistSimplified;
import se.michaelthelin.spotify.model_objects.specification.Track;

import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.UUID;

public class CBTrack implements Comparable<CBTrack>{
    private final SimpleTrack track;
    @Expose
    private String time;
    private boolean published;
    private String uuid;

    public CBTrack(Track track, ZonedDateTime time){
        this.track = new SimpleTrack(track);
        this.time = time.toString();
        this.uuid = UUID.randomUUID().toString();
    }

    public SimpleTrack getTrack() {
        return track;
    }

    public ZonedDateTime getTime() {
        return ZonedDateTime.parse(time);
    }

    public boolean isPublished() {
        return published;
    }

    public CBTrack setPublished(boolean published) {
        this.published = published;
        return this;
    }
    public void setTime(ZonedDateTime time) {
        this.time = time.toString();
    }
    @Override
    public int compareTo(@NotNull CBTrack o) {
        return this.time.compareTo(o.time);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CBTrack cbTrack = (CBTrack) o;
        return Objects.equals(uuid, cbTrack.uuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uuid);
    }

    public SpotifySong toSong(){
        StringBuilder artist = new StringBuilder();
        for (ArtistSimplified trackArtist : track.getArtists()) {
            artist.append(trackArtist.getName()).append("; ");
        }
        return new SpotifySong(track.getName(), artist.substring(0, artist.length() -2), track.getAlbumName(), 1);
    }


    class SimpleTrack{
        private String name;
        private String id;
        private String albumImageURL;
        private ArtistSimplified[] artists;
        private int trackNumber;
        private String albumName;
        private String albumID;
        private String previewURL;

        public SimpleTrack(Track track){
            this.name = track.getName();
            this.id = track.getId();
            this.albumName = track.getAlbum().getName();
            this.albumImageURL = track.getAlbum().getImages()[0].getUrl();
            this.artists = track.getArtists();
            this.trackNumber = track.getTrackNumber();
            this.albumID = track.getAlbum().getId();
            this.previewURL = track.getPreviewUrl();
        }

        public String getName() {
            return name;
        }

        public String getId() {
            return id;
        }

        public String getAlbumImageURL() {
            return albumImageURL;
        }

        public ArtistSimplified[] getArtists() {
            return artists;
        }

        public int getTrackNumber() {
            return trackNumber;
        }

        public String getAlbumName() {
            return albumName;
        }

        public String getAlbumID() {
            return albumID;
        }

        public String getPreviewURL() {
            return previewURL;
        }
    }
}
