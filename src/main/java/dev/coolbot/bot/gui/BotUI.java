package dev.coolbot.bot.gui;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.S3Config;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.*;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.DefaultCaret;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Timer;
import java.util.*;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllDocumentsInColl;
import static dev.coolbot.bot.db.dbutils.GuildsUtils.fixGuildConfigs;
import static dev.coolbot.bot.utils.ConfigUtils.loadConfig;
import static dev.coolbot.bot.utils.ConfigUtils.saveConfig;
import static dev.coolbot.bot.utils.Log.logInfo;

/**
 * Class representing the BotUI component of the application.
 * BotUI is responsible for managing the user interface of the bot.
 */
public class BotUI {
    public JPanel mainPanel;
    public JTabbedPane tabbedPane;
    public JPanel logPanel;
    public JScrollPane logScrollPane;
    private JTextArea logTextArea;  // Made private, accessed via getter
    public JPanel configPane;
    public JLabel uptimeLabel;
    public JTextField tfBotToken;
    public JTextField tfBotPrefix;
    public JTextField tfOwnerID;
    public JTextField tfOwnerName;
    public JTextField tfMongoURI;
    public JTextField tfMongoDBName;
    public JTextField tfOAIToken;
    public JCheckBox cbOAI;
    public JTextField tfCDNURL;
    public JCheckBox cbMFA;
    public JTextField tfS3Key;
    public JTextField tfS3Secret;
    public JButton saveConfigButton;
    public JButton loadBackupButton;
    public JButton saveBackupButton;
    public JButton loadFromFileButton;
    public JButton fullConfigEditorButton;
    public JLabel lbConfigStatus;
    public JPanel actionsPanel;
    public JButton btnStop;
    public JButton btnRestart;
    public JComboBox<String> cmGuildSelect;
    public JComboBox<String> cmChannelSelect;
    public JTextArea taMessageBox;
    public JButton btnSendMessage;
    public JButton btnRefresh;
    public JComboBox<String> cmGuildSelectConfig;
    public JButton btnGuildUIGo;
    public JCheckBox cbGuildConfigJson;
    public JCheckBox cbConnectDiscord;
    public JCheckBox cbConnected;
    public JCheckBox cbActive;
    public JTextField tfAPIURL;
    public JButton btnFixGuilds;
    public JCheckBox cbPublic;
    public JTextField tfIssuesURL;
    public JTextField tfVersion;
    public JButton btnDoUpdate;
    public JButton btnGuildTransition;
    public JTextField tfGuildUIID;
    public JButton btnGuildUIStart;
    boolean configHadFocusBefore = false;
    String[] guilds;
    String[] channels;
    long selLastTriggered;
    private JTextField tfTotalGuildsDSGD;
    private JTextField tfTotalUsersDSGD;
    private JTextField tfTotalChannels;
    private JTextField tfTotalRoles;
    private JTextField tfTotalMessages;
    private JTextField tfTotalStars;
    private JTextField tfTotalRRoles;
    private JTextField tfTotalUsersDB;
    private JTextField tfTotalGuildsDB;
    private JLabel lbLastUpdated;
    private JTable tblGuildStats;
    private JButton btnMoreStats;
    private JButton btnGuildConfigEdit;
    private JButton btnGuildConfigEditJson;
    private JButton shutdownJDAButton;
    private JButton startupJDAButton;
    private JButton exportCommandJSONButton;
    private JButton debugUIButton;
    private JButton btnResetAPIToken;
    private JTextField tfAPIToken;
    private JComboBox cbLogLevel;
    private JCheckBox cbANSILog;
    private JTextField tfFNAPIKey;
    private JCheckBox cbFNCommands;
    private JTextField tfMongoDashURI;
    private JTextField tfSpotifySecret;
    private JTextField tfSpotifyID;
    private JTextField tfAuthSecret;
    private final int MAX_LOG_LINES = 200;

    /**
     * Gets the log text area, initializing it if necessary.
     * This ensures thread-safe lazy initialization and prevents NullPointerExceptions.
     * 
     * @return the JTextArea used for logging, never null after first call
     */
    public JTextArea getLogTextArea() {
        if (logTextArea == null) {
            synchronized (this) {
                if (logTextArea == null) {
                    createUIComponents();
                }
            }
        }
        return logTextArea;
    }

    /**
     * Class representing the BotUI component of the application.
     * BotUI is responsible for managing the user interface of the bot.
     */
    public BotUI() {
        // Initialize log text area via getter to ensure it exists
        JTextArea logArea = getLogTextArea();
        if (logArea != null) {
            DefaultCaret caret = (DefaultCaret) logArea.getCaret();
            caret.setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);
        }

        // Initialize tab operations after ensuring components are ready
        // Use SwingUtilities.invokeLater to defer until after form builder initialization
        final boolean connect = Bot.config.connect;
        javax.swing.SwingUtilities.invokeLater(() -> {
            try {
                if (tabbedPane != null) {
                    // Check if tabs exist before enabling/disabling them
                    if (tabbedPane.getTabCount() > 5) {
                        tabbedPane.setEnabledAt(5, connect);
                    }
                    if (tabbedPane.getTabCount() > 4) {
                        tabbedPane.setEnabledAt(4, connect);
                    }
                    if (tabbedPane.getTabCount() > 3) {
                        tabbedPane.setEnabledAt(3, connect);
                    }
                }

                // Add Thread Monitor tab (with error handling)
                if (tabbedPane != null) {
                    try {
                        ThreadMonitorPanel threadMonitorPanel = new ThreadMonitorPanel();
                        tabbedPane.addTab("Thread Monitor", threadMonitorPanel);
                    } catch (Exception e) {
                        Log.logStackTrace(e);
                        Log.format(LogLevel.ERROR, "Failed to initialize Thread Monitor panel: " + e.getMessage());
                    }
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
                Log.format(LogLevel.ERROR, "Failed to initialize tabbed pane operations: " + e.getMessage());
            }
        });

        addComponentListeners();


        new Timer().schedule(new TimerTask() {
            public void run() {
                RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
                if (uptimeLabel != null) {
                    uptimeLabel.setText("Up for " + GeneralUtils.getUptime(bean.getUptime()));
                }
                try {
                    if (cbConnected != null) {
                        if (Bot.jda != null) {
                            cbConnected.setSelected(Bot.jda.getStatus().equals(JDA.Status.CONNECTED));
                        } else {
                            cbConnected.setSelected(false);
                        }
                    }
                    
                    // Update active status based on isReady flag
                    // If isReady is true, the bot is actively processing interactions
                    if (cbActive != null) {
                        boolean wasSelected = cbActive.isSelected();
                        boolean shouldBeSelected = Bot.isReady;
                        if (wasSelected != shouldBeSelected) {
                            cbActive.setSelected(shouldBeSelected);
                        }
                    } else {
                        // Log warning if cbActive is null (shouldn't happen if form is properly bound)
                        if (System.currentTimeMillis() % 10000 < 1000) { // Log once every 10 seconds to avoid spam
                            Log.warn("cbActive is null - GUI field may not be properly initialized");
                        }
                    }

                } catch (Exception e) {
                    Log.logStackTrace(e);
                }

                Set<Thread> threadSet = Thread.getAllStackTraces().keySet();
                threadSet.forEach(thread -> thread.setUncaughtExceptionHandler(new CBUncaughtExceptionHandler()));

                // Use getter to safely access logTextArea
                JTextArea logArea = getLogTextArea();
                if (logArea == null) {
                    return;
                }
                
                int logLines = logArea.getLineCount();
                StringBuilder newLog = new StringBuilder();
                if(logLines > MAX_LOG_LINES){
                    String[] split = logArea.getText().split("\n");
                    newLog.append("cut off previous log...");
                    for(int i = MAX_LOG_LINES; i > 0; i--){
                        newLog.append("\n");
                        newLog.append(split[split.length - i]);
                    }
                    newLog.append("\n");

                    logArea.setText(newLog.toString());
                }

                try {
                    if (Math.round((float) bean.getUptime() / 1000) % 15 == 0 || bean.getUptime() < 10000) {
                        EmbedBuilder eb = null;
                        Set<String> members = new HashSet<>();
                        Set<String> channels = new HashSet<>();
                        Set<String> roles = new HashSet<>();
                        String[] guildColumns = {"ID", "Name", "Owner Name (ID)", "Members", "Channels", "Tags"};
                        DefaultTableModel tabelModel = new DefaultTableModel(guildColumns, 0);
                        for (GuildManager manager : Bot.guildManagers.values()) {
                            for (Member member : manager.getMembers()) {
                                members.add(member.getId());
                            }
                            for (GuildChannel channel : manager.getChannels()) {
                                channels.add(channel.getId());
                            }
                            for (Role role : manager.getRoles()) {
                                roles.add(role.getId());
                            }

                            Guild guild = manager.guild;
                            Member owner = guild.getOwner();
                            GuildConfig config = manager.getConfig();
                            Object[] guildRow = {guild.getId(), guild.getName(), String.format("%s (%s)", owner.getUser().getName(), owner.getId()), guild.getMembers().size(), guild.getChannels().size(), config.getTagMap().size()};
                            tabelModel.addRow(guildRow);
                        }

                        updateTextField(tfTotalGuildsDSGD, connect ? Bot.guildManagers.size() : "?");
                        updateTextField(tfTotalGuildsDB, getAllDocumentsInColl("guilds").estimatedDocumentCount());
                        updateTextField(tfTotalChannels, connect ? channels.size() : "?");
                        updateTextField(tfTotalRoles, connect ? roles.size() : "?");
                        updateTextField(tfTotalUsersDSGD, connect ? members.size() : "?");

                        updateTextField(tfTotalUsersDB, getAllDocumentsInColl("users").estimatedDocumentCount());

                        updateTextField(tfTotalMessages, getAllDocumentsInColl("guildmessages").estimatedDocumentCount());
                        updateTextField(tfTotalStars, getAllDocumentsInColl("starboard").estimatedDocumentCount());
                        updateTextField(tfTotalRRoles, getAllDocumentsInColl("reactionroles").estimatedDocumentCount());
                        lbLastUpdated.setText(String.format("Last updated: %s", new SimpleDateFormat("kk:mm:ss").format(new Date().getTime())));

                        DefaultTableModel currentModel = (DefaultTableModel) tblGuildStats.getModel();
                        if (!tabelModel.getDataVector().equals(currentModel.getDataVector())) {
                            tblGuildStats.setModel(tabelModel);
                        }
                    }

                } catch (Exception e) {
                    Log.format(LogLevel.FATAL, "Failed while updating stats table");
                    Log.logStackTrace(e);
                }

            }
        }, 0, 1000);


    }

    void updateTextField(JTextField field, Object value) {
        field.setText(value.toString());
    }


    public void updateConfigScreen() {
        this.tfBotToken.setText(Bot.config.getToken());
        this.tfBotPrefix.setText(Bot.config.getPrefix());
        this.tfOwnerID.setText(Bot.config.getOwnerID());
        if (Bot.jda != null) {
            User owner = Bot.jda.getUserById(Bot.config.getOwnerID());
            if (owner != null) {

                this.tfOwnerName.setText(owner.getEffectiveName());
            } else {
                this.tfOwnerName.setText("Name lookup failed");
            }
        } else {
            this.tfOwnerName.setText("Not connected to Discord!");
        }
        this.tfAuthSecret.setText(Bot.config.getJWTSecret());
        this.tfMongoURI.setText(Bot.config.getDatabaseURL());
        this.tfMongoDBName.setText(Bot.config.getDatabaseName());
        this.tfOAIToken.setText(Bot.config.getOpenRouterAPIKey());
        this.cbOAI.setSelected(Bot.config.isOAI());
        this.tfCDNURL.setText(Bot.config.getCdnURL());
        this.tfAPIURL.setText(Bot.config.apiURL);
        this.cbMFA.setSelected(Bot.config.isDoMFA());
        this.tfS3Key.setText(Bot.config.getS3Config().getS3_KEY());
        this.tfS3Secret.setText(Bot.config.getS3Config().getS3_SECRET());
        this.cbConnectDiscord.setSelected(Bot.config.connect);
        this.cbPublic.setSelected(Bot.config.isPublicOnInternet);
        this.tfIssuesURL.setText(Bot.config.issuesURL);
        this.tfAPIToken.setText(Bot.config.getAPIBearer());
        this.cbLogLevel.setSelectedItem(Bot.config.getLogLevel().toString());
        this.cbANSILog.setSelected(Bot.config.isAnsiLogFile());
        this.cbFNCommands.setSelected(Bot.config.isFnCommands());
        this.tfFNAPIKey.setText(Bot.config.getFNAPIKey());
        this.tfMongoDashURI.setText(Bot.config.getDashMongoURI());
        this.tfSpotifyID.setText(Bot.config.getSpotifyClientId());
        this.tfSpotifySecret.setText(Bot.config.getSpotifyClientSecret());
    }

    public void setRunningConfig() {
        Bot.config.setToken(this.tfBotToken.getText());
        Bot.config.setPrefix(this.tfBotPrefix.getText());
        Bot.config.setOwnerID(this.tfOwnerID.getText());
        Bot.config.setDatabaseURL(this.tfMongoURI.getText());
        Bot.config.setDatabaseName(this.tfMongoDBName.getText());
        Bot.config.setOpenRouterAPIKey(this.tfOAIToken.getText());
        Bot.config.setOAI(this.cbOAI.isSelected());
        Bot.config.setCdnURL(this.tfCDNURL.getText());
        Bot.config.apiURL = this.tfAPIURL.getText();
        Bot.config.setDoMFA(this.cbMFA.isSelected());
        Bot.config.setS3Config(S3Config.merge(
                Bot.config.getS3Config(),
                new S3Config(this.tfS3Key.getText(), this.tfS3Secret.getText())));
        Bot.config.connect = this.cbConnectDiscord.isSelected();
        Bot.config.isPublicOnInternet = cbPublic.isSelected();
        Bot.config.issuesURL = tfIssuesURL.getText();
        Bot.config.setAPIBearer(tfAPIToken.getText());
        Bot.config.setLogLevel(LogLevel.valueOf(cbLogLevel.getSelectedItem().toString()));
        Bot.config.setAnsiLogFile(cbANSILog.isSelected());
        Bot.config.setFnCommands(cbFNCommands.isSelected());
        Bot.config.setFNAPIKey(tfFNAPIKey.getText());
        Bot.config.setDashMongoURI(tfMongoDashURI.getText());
        Bot.config.setSpotifyClientSecret(tfSpotifySecret.getText());
        Bot.config.setSpotifyClientId(tfSpotifyID.getText());
        Bot.config.setJWTSecret(tfAuthSecret.getText());
    }


    private void createUIComponents() {

        logTextArea = new JTextArea("");
        logTextArea.setAutoscrolls(true);
        logTextArea.setBackground(Color.black);
        String[] guildColumns = {"ID", "Name", "Owner Name (ID)", "Members"};
        JTable gStatsTable = new JTable(new DefaultTableModel(guildColumns, 0)) {
            @Override
            public boolean editCellAt(int row, int column) {
                return false;
            }

            @Override
            public boolean editCellAt(int row, int column, EventObject e) {
                return false;
            }
        };
        gStatsTable.setShowGrid(true);
        tblGuildStats = gStatsTable;

    }


    private void addComponentListeners() {
        if (debugUIButton != null) {
            debugUIButton.addActionListener(e -> new DebugUI().setVisible(true));
        }

        if (btnResetAPIToken != null) {
            btnResetAPIToken.addActionListener(e -> tfAPIToken.setText(HashingUtil.getNextSalt(48)));
        }

        if (shutdownJDAButton != null) {
            shutdownJDAButton.addActionListener(e -> {
                Log.info("JDA Shutdown started");
                Bot.jda.shutdown();
                try {
                    if (Bot.jda.awaitShutdown()) {
                        Log.info("Shutdown complete!");
                        JOptionPane.showMessageDialog(mainPanel, "The JDA has been shutdown successfully!");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(ex);
                }
            });
        }

        if (startupJDAButton != null) {
            startupJDAButton.addActionListener(e -> {
                if (Bot.jda == null) {
                    Bot.jda = Bot.createJDA();
                    JOptionPane.showMessageDialog(mainPanel, "New JDA created and replaced!");
                    return;
                }
                if (!Bot.jda.getStatus().equals(JDA.Status.SHUTDOWN)) {
                    JOptionPane.showMessageDialog(mainPanel, "You must first shutdown the JDA before attempting to start a new one!");
                } else {
                    Bot.jda = Bot.createJDA();
                    JOptionPane.showMessageDialog(mainPanel, "New JDA created and replaced!");
                }
            });
        }
        if (exportCommandJSONButton != null) {
            exportCommandJSONButton.addActionListener(e -> {
                if (Bot.config.connect) {
                    List<CommandExportData> data = new ArrayList<>();
                    Bot.globalInteractionsManager.slashCommandHandler.getCommands()
                            .forEach(command -> data.add(new CommandExportData(command)));
                    boolean success = FileUtils.writeToJson("command_export.json", data);
                    JOptionPane.showMessageDialog(mainPanel, "The operation " + (success ? "was completed" : "failed"));
                }
            });
        }

        if (tabbedPane != null) {
            tabbedPane.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!configHadFocusBefore) {
                        updateConfigScreen();
                        configHadFocusBefore = true;
                        if (lbConfigStatus != null) {
                            lbConfigStatus.setText("Loaded previous config");
                        }
                    }
                }
            });
        }
        if (saveBackupButton != null) {
            saveBackupButton.addActionListener(e -> {
                saveConfig(".bak");
                updateConfigScreen();
                lbConfigStatus.setText("Saved a backup of the running config as coolbot.cfg.bak");
            });
        }
        if (loadBackupButton != null) {
            loadBackupButton.addActionListener(e -> {
                loadConfig(".bak");
                updateConfigScreen();
                lbConfigStatus.setText("Loaded coolbot.cfg.bak to the running config, any bot token / db changes will need a restart");
            });
        }
        if (saveConfigButton != null) {
            saveConfigButton.addActionListener(e -> {
                setRunningConfig();
                saveConfig();
                updateConfigScreen();
                lbConfigStatus.setText("Updated running config with changes and saved to coolbot.cfg, must restart if bot token / db changed!");
            });
        }
        if (fullConfigEditorButton != null) {
            fullConfigEditorButton.addActionListener(e -> {
                java.awt.Window win = SwingUtilities.getWindowAncestor(mainPanel);
                BotConfigEditorDialog dlg = new BotConfigEditorDialog(win instanceof Frame ? (Frame) win : null);
                dlg.setVisible(true);
            });
        }
        if (loadFromFileButton != null) {
            loadFromFileButton.addActionListener(e -> {
                loadConfig();
                updateConfigScreen();
                lbConfigStatus.setText("Loaded config from file, must restart if bot token / db changed!");
            });
        }
        if (btnRestart != null) {
            btnRestart.addActionListener(e -> GeneralUtils.restartBot());
        }
        if (btnStop != null) {
            btnStop.addActionListener(e -> GeneralUtils.stopBot());
        }

        // Message controls are not present in BotUI.form; skip when unbound so construction doesn't NPE.
        if (btnRefresh != null) {
            btnRefresh.addActionListener(e -> {
                List<String> guildList = new ArrayList<>();
                for (Guild guild : Bot.jda.getGuilds()) {
                    guildList.add(guild.getName() + ":" + guild.getId());
                }
                guilds = guildList.toArray(new String[0]);
                cmGuildSelect.setModel(new DefaultComboBoxModel<>(guilds));
            });
        }
        if (cmChannelSelect != null) {
            cmChannelSelect.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                    List<String> channelList = new ArrayList<>();
                    Guild guild;
                    try {
                        guild = Bot.jda.getGuildById(cmGuildSelect.getSelectedItem().toString().split(":")[1]);
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(new JFrame(), "There was a failure loading the channel list. Have you selected a guild?\n" + ex.getClass());
                        return;
                    }
                    for (GuildChannel channel : guild.getChannels()) {
                        if (channel.getType().equals(ChannelType.TEXT)) {
                            channelList.add(channel.getName() + ":" + channel.getId());
                        }
                    }
                    channels = channelList.toArray(new String[0]);
                    cmChannelSelect.setModel(new DefaultComboBoxModel<>(channels));
                }

                @Override
                public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                }

                @Override
                public void popupMenuCanceled(PopupMenuEvent e) {
                }
            });
        }
        if (btnSendMessage != null) {
            btnSendMessage.addActionListener(e -> {
                try {
                    String[] guildSplit = cmGuildSelect.getSelectedItem().toString().split(":");
                    String[] channelSplit = cmChannelSelect.getSelectedItem().toString().split(":");
                    logInfo("Attempting to send message to channel " + channelSplit[0] + " in guild " + guildSplit[0] + " from gui");
                    Bot.jda.getGuildById(guildSplit[1])
                            .getTextChannelById(channelSplit[1])
                            .sendMessage(taMessageBox.getText()).queue();
                    taMessageBox.setText("");
                } catch (Exception ex) {
                    Log.logStackTrace(ex);
                    JOptionPane.showMessageDialog(new JFrame(), "There was a failure sending the message.\n" + ex.getClass());
                }
            });
        }

        if (btnFixGuilds != null) {
            btnFixGuilds.addActionListener(e -> {
                int updateTotal = fixGuildConfigs();
                JOptionPane.showMessageDialog(null, "Complete! Updated " + updateTotal + " fields.");
            });
        }
        if (btnDoUpdate != null) {
            btnDoUpdate.addActionListener(e -> {
                boolean doUpdate = UpdateUtils.downloadUpdaterJAR() && UpdateUtils.downloadUpdatedJAR(tfVersion.getText());
                if (doUpdate) {
                    UpdateUtils.doUpdate(tfVersion.getText());
                } else {
                    JOptionPane.showMessageDialog(null, "Error! Canceling update");
                }
            });
        }

        if (btnGuildConfigEdit != null) {
            btnGuildConfigEdit.addActionListener(e -> openGuildEditor(false));
        }
        if (btnGuildConfigEditJson != null) {
            btnGuildConfigEditJson.addActionListener(e -> openGuildEditor(true));
        }
    }

    private void openGuildEditor(boolean jsonOnly) {
        try {
            Guild guild = Bot.jda.getGuildById((String) tblGuildStats.getValueAt(tblGuildStats.getSelectedRow(), 0));
            GuildUI guildUI = new GuildUI(guild, jsonOnly);
            guildUI.setVisible(true);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            JOptionPane.showMessageDialog(new JFrame(), "There was an error with the config.\n" + ex.getClass());
        }
    }
}
