package dev.coolbot.bot.db.objects.games;

public class CoinflipGame extends GenericGame {
    public long betAmount;
    public String playerChoice;
    public String result;
    public boolean flipped;
    public String messageID;

    public CoinflipGame(String gameID, String ownerID, String guildID, String channelID, long betAmount, String playerChoice) {
        super(gameID, GameType.COINFLIP, ownerID, guildID, channelID);
        this.betAmount = betAmount;
        this.playerChoice = playerChoice;
        this.flipped = false;
        this.state = GameState.ONGOING;
    }

    public void flip() {
        if (flipped) {
            return;
        }
        this.result = Math.random() < 0.5 ? "HEADS" : "TAILS";
        this.flipped = true;
    }

    public boolean isWin() {
        return flipped && result.equals(playerChoice);
    }
}



