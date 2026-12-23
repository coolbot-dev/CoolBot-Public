package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.api.v1.dataobject.APIMember;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.mediagallery.MediaGallery;
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.*;
import java.util.stream.Collectors;

public class Poll extends DBObject {

    public enum State {
        TEMPLATE,
        INSTANCE,
        CLOSED
    }

    private String guildID;
    private String channelID;
    private String messageID;
    private String ownerID;
    private APIMember owner;
    private String name;
    private String description;
    private State state;
    private String parentTemplateId;
    private LinkedHashMap<String, PollChoice> choices;
    private int maxChoicesPerUser; // 1-25
    private boolean anonymous;
    private long endTime; // Unix seconds, 0 = no timer
    private long closedAt;
    private String closedBy; // "timer", "button", or ownerId
    private long createdAt;
    private long lastUpdated;
    private List<String> mediaUrls; // Up to 4 image URLs
    /** When non-empty, only members with at least one of these role IDs may vote (requires plan capability). */
    private List<String> voterRoleIds = new ArrayList<>();

    public Poll(String guildID, String ownerID, APIMember owner, String name, String description) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildID = guildID;
        this.channelID = null;
        this.messageID = null;
        this.ownerID = ownerID;
        this.owner = owner;
        this.name = name;
        this.description = description != null ? description : "";
        this.state = State.TEMPLATE;
        this.parentTemplateId = null;
        this.choices = new LinkedHashMap<>();
        this.maxChoicesPerUser = 1;
        this.anonymous = false;
        this.endTime = 0;
        this.closedAt = 0;
        this.closedBy = null;
        this.createdAt = System.currentTimeMillis() / 1000;
        this.lastUpdated = 0;
        this.mediaUrls = new ArrayList<>();
        this.voterRoleIds = new ArrayList<>();
    }

    public List<String> getVoterRoleIds() {
        return voterRoleIds != null ? voterRoleIds : new ArrayList<>();
    }

    public Poll setVoterRoleIds(List<String> voterRoleIds) {
        if (voterRoleIds == null || voterRoleIds.isEmpty()) {
            this.voterRoleIds = new ArrayList<>();
            return this;
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String id : voterRoleIds) {
            if (id != null && !id.isBlank() && id.matches("\\d{17,20}")) {
                unique.add(id.trim());
            }
            if (unique.size() >= 25) {
                break;
            }
        }
        this.voterRoleIds = new ArrayList<>(unique);
        return this;
    }

    public boolean hasVoterRoleRestriction() {
        return !getVoterRoleIds().isEmpty();
    }

    public String getGuildID() { return guildID; }
    public Poll setGuildID(String guildID) { this.guildID = guildID; return this; }

    public String getChannelID() { return channelID; }
    public Poll setChannelID(String channelID) { this.channelID = channelID; return this; }

    public String getMessageID() { return messageID; }
    public Poll setMessageID(String messageID) { this.messageID = messageID; return this; }

    public String getOwnerID() { return ownerID; }
    public Poll setOwnerID(String ownerID) { this.ownerID = ownerID; return this; }

    public APIMember getOwner() { return owner; }
    public Poll setOwner(APIMember owner) { this.owner = owner; return this; }

    public String getName() { return name; }
    public Poll setName(String name) { this.name = name; return this; }

    public String getDescription() { return description; }
    public Poll setDescription(String description) { this.description = description != null ? description : ""; return this; }

    public State getState() { return state; }
    public Poll setState(State state) { this.state = state; return this; }

    public String getParentTemplateId() { return parentTemplateId; }
    public Poll setParentTemplateId(String parentTemplateId) { this.parentTemplateId = parentTemplateId; return this; }

    public LinkedHashMap<String, PollChoice> getChoices() { return choices; }
    public Poll setChoices(LinkedHashMap<String, PollChoice> choices) { this.choices = choices != null ? choices : new LinkedHashMap<>(); return this; }

    public int getMaxChoicesPerUser() { return maxChoicesPerUser; }
    public Poll setMaxChoicesPerUser(int maxChoicesPerUser) {
        this.maxChoicesPerUser = Math.max(1, Math.min(25, maxChoicesPerUser));
        return this;
    }

    public boolean isAnonymous() { return anonymous; }
    public Poll setAnonymous(boolean anonymous) { this.anonymous = anonymous; return this; }

    public long getEndTime() { return endTime; }
    public Poll setEndTime(long endTime) { this.endTime = endTime; return this; }

    public long getClosedAt() { return closedAt; }
    public Poll setClosedAt(long closedAt) { this.closedAt = closedAt; return this; }

    public String getClosedBy() { return closedBy; }
    public Poll setClosedBy(String closedBy) { this.closedBy = closedBy; return this; }

    public long getCreatedAt() { return createdAt; }
    public Poll setCreatedAt(long createdAt) { this.createdAt = createdAt; return this; }

    public long getLastUpdated() { return lastUpdated; }
    @Override
    public void setLastUpdated(long lastUpdated) {
        this.lastUpdated = lastUpdated;
        super.setLastUpdated(lastUpdated);
    }

    public List<String> getMediaUrls() { return mediaUrls != null ? mediaUrls : new ArrayList<>(); }
    public Poll setMediaUrls(List<String> mediaUrls) {
        this.mediaUrls = mediaUrls != null ? mediaUrls.stream()
                .filter(u -> u != null && !u.isBlank())
                .limit(4)
                .collect(Collectors.toList()) : new ArrayList<>();
        return this;
    }

    /**
     * Apply vote: remove user from all choices, add to selected choices.
     * Always allows changing vote.
     */
    public void applyVote(String userId, List<String> selectedChoiceIds) {
        for (PollChoice choice : choices.values()) {
            choice.getVoterIds().remove(userId);
        }
        for (String choiceId : selectedChoiceIds) {
            PollChoice choice = choices.get(choiceId);
            if (choice != null) {
                choice.getVoterIds().add(userId);
            }
        }
    }

    /**
     * Get top winners based on maxChoicesPerUser.
     * Returns all tied at Nth place; zero-vote options not included as winners.
     */
    public List<PollChoice> getTopWinners() {
        List<PollChoice> sorted = choices.values().stream()
                .filter(c -> c.getVoteCount() > 0)
                .sorted((a, b) -> Integer.compare(b.getVoteCount(), a.getVoteCount()))
                .collect(Collectors.toList());
        if (sorted.isEmpty()) return sorted;
        int nthScore = sorted.size() >= maxChoicesPerUser
                ? sorted.get(maxChoicesPerUser - 1).getVoteCount()
                : sorted.get(sorted.size() - 1).getVoteCount();
        return sorted.stream()
                .filter(c -> c.getVoteCount() >= nthScore && c.getVoteCount() > 0)
                .limit(maxChoicesPerUser)
                .collect(Collectors.toList());
    }

    /**
     * Get choices that tie for the Nth winner position.
     */
    public List<PollChoice> getTiedAtNthPlace(int n) {
        List<PollChoice> sorted = choices.values().stream()
                .filter(c -> c.getVoteCount() > 0)
                .sorted((a, b) -> Integer.compare(b.getVoteCount(), a.getVoteCount()))
                .collect(Collectors.toList());
        if (sorted.isEmpty() || n > sorted.size()) return Collections.emptyList();
        int nthScore = sorted.get(Math.min(n - 1, sorted.size() - 1)).getVoteCount();
        return sorted.stream()
                .filter(c -> c.getVoteCount() == nthScore)
                .collect(Collectors.toList());
    }

    public boolean isInstance() { return state == State.INSTANCE; }
    public boolean isClosed() { return state == State.CLOSED; }
    public boolean isTemplate() { return state == State.TEMPLATE; }

    public Container asContainer() {
        List<ContainerChildComponent> children = new ArrayList<>();

        // Title
        children.add(TextDisplay.of(name));
        StringBuilder headerInfo = new StringBuilder();
        headerInfo.append("-# Created by: <@").append(ownerID).append(">\n");
        if (description != null && !description.isBlank()) {
            headerInfo.append(description).append("\n");
        }
        if (endTime > 0 && state == State.INSTANCE) {
            headerInfo.append("Ends: <t:").append(endTime).append(":F>\n");
        }
        if (state == State.CLOSED && closedAt > 0) {
            headerInfo.append("Closed: <t:").append(closedAt).append(":F>");
        }
        children.add(TextDisplay.of(headerInfo.toString()));
        List<String> media = getMediaUrls();
        if (!media.isEmpty()) {
            List<MediaGalleryItem> items = new ArrayList<>();
            for (String url : media) {
                if (url != null && !url.isBlank()) items.add(MediaGalleryItem.fromUrl(url));
            }
            if (!items.isEmpty()) children.add(MediaGallery.of(items));
        }
        children.add(Separator.create(true, Separator.Spacing.LARGE));

        // Choices with vote counts
        List<PollChoice> orderedChoices = choices.values().stream()
                .sorted(Comparator.comparingInt(PollChoice::getOrder))
                .collect(Collectors.toList());

        boolean hideZeroVotes = orderedChoices.size() > 8;
        List<PollChoice> choicesToShow = hideZeroVotes
                ? orderedChoices.stream().filter(c -> c.getVoteCount() > 0).collect(Collectors.toList())
                : orderedChoices;
        boolean anyHidden = hideZeroVotes && orderedChoices.size() != choicesToShow.size();

        StringBuilder choicesDisplay = new StringBuilder();
        choicesDisplay.append("### Options\n");
        if (anyHidden) {
            choicesDisplay.append("_Choices with no votes are not shown._\n\n");
        }
        for (PollChoice choice : choicesToShow) {
            int count = choice.getVoteCount();
            choicesDisplay.append("**").append(choice.getLabel()).append("**");
            if (count == 0) {
                choicesDisplay.append(" - No votes");
            } else {
                choicesDisplay.append(" - ").append(count).append(" vote").append(count != 1 ? "s" : "");
                if (!anonymous) {
                    for (String voterId : choice.getVoterIds()) {
                        choicesDisplay.append("\n- <@").append(voterId).append(">");
                    }
                }
            }
            choicesDisplay.append("\n");
        }
        children.add(TextDisplay.of(choicesDisplay.toString()));

        if (state == State.INSTANCE) {
            // Vote select menu
            if (!orderedChoices.isEmpty() && orderedChoices.size() <= 25) {
                List<SelectOption> options = new ArrayList<>();
                for (PollChoice choice : orderedChoices) {
                    String label = choice.getLabel();
                    if (label.length() > 100) label = label.substring(0, 97) + "...";
                    options.add(SelectOption.of(label, choice.getId()));
                }
                int minMax = Math.max(1, Math.min(maxChoicesPerUser, options.size()));
                String placeholder = maxChoicesPerUser == 1
                        ? "Select your choice"
                        : "Select " + maxChoicesPerUser + " choices";
                StringSelectMenu menu = StringSelectMenu.create("poll_vote:" + getSnowflakeID())
                        .addOptions(options)
                        .setPlaceholder(placeholder)
                        .setRequiredRange(minMax, minMax)
                        .build();
                children.add(ActionRow.of(menu));
            }

            // Close button
            children.add(ActionRow.of(
                    Button.danger("poll_close:" + getSnowflakeID(), "Close Poll")
            ));
        } else if (state == State.CLOSED) {
            // All choices tied for first place (matches web display)
            List<PollChoice> withVotes = choices.values().stream()
                    .filter(c -> c.getVoteCount() > 0)
                    .sorted((a, b) -> Integer.compare(b.getVoteCount(), a.getVoteCount()))
                    .collect(Collectors.toList());
            if (!withVotes.isEmpty()) {
                int topScore = withVotes.get(0).getVoteCount();
                List<PollChoice> winners = withVotes.stream()
                        .filter(c -> c.getVoteCount() == topScore)
                        .collect(Collectors.toList());
                StringBuilder winnersDisplay = new StringBuilder();
                winnersDisplay.append("## Results\n");
                if (winners.size() > 1) {
                    winnersDisplay.append("## Tied: ").append(winners.stream().map(PollChoice::getLabel).collect(Collectors.joining(", ")));
                } else {
                    winnersDisplay.append("- **").append(winners.get(0).getLabel()).append("** - ")
                            .append(topScore).append(" vote").append(topScore != 1 ? "s" : "").append("\n");
                }
                children.add(TextDisplay.of(winnersDisplay.toString()));
            }
        }

        children.add(TextDisplay.of("ID: `" + getSnowflakeID() + "`"));
        return Container.of(children);
    }

    public static class PollChoice {
        private String id;
        private String label;
        private int order;
        private Set<String> voterIds;

        public PollChoice(String id, String label, int order) {
            this.id = id;
            this.label = label != null ? label : "";
            this.order = order;
            this.voterIds = new HashSet<>();
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label != null ? label : ""; }

        public int getOrder() { return order; }
        public void setOrder(int order) { this.order = order; }

        public Set<String> getVoterIds() {
            if (voterIds == null) voterIds = new HashSet<>();
            return voterIds;
        }
        public void setVoterIds(Set<String> voterIds) { this.voterIds = voterIds != null ? voterIds : new HashSet<>(); }

        public int getVoteCount() { return voterIds != null ? voterIds.size() : 0; }
    }
}
