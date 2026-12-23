package dev.coolbot.bot.gui;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.S3Config;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.CommandExportData;
import dev.coolbot.bot.utils.FileUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.UpdateUtils;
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
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EventObject;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllDocumentsInColl;
import static dev.coolbot.bot.db.dbutils.GuildsUtils.fixGuildConfigs;
import static dev.coolbot.bot.utils.ConfigUtils.loadConfig;
import static dev.coolbot.bot.utils.ConfigUtils.saveConfig;
import static dev.coolbot.bot.utils.Log.logInfo;

/**
 * Full code-built control window used when the IntelliJ form-bound {@link BotUI} is unavailable
 * (Gradle/jar builds without form instrumentation). Mirrors the form UI: log, config, actions,
 * stats, guild config editing, messaging, and thread monitor.
 */
public final class SimpleBotWindow {
    private static final int MAX_LOG_LINES = 1000;

    private final JFrame frame;
    private final JTextArea logArea = new JTextArea();
    private final JLabel uptimeLabel = new JLabel("Up for ...");
    private final JCheckBox cbConnected = new JCheckBox("Connected");
    private final JCheckBox cbActive = new JCheckBox("Active");
    private final JLabel lbConfigStatus = new JLabel(" ");
    private final JLabel lbLastUpdated = new JLabel("Last updated: never");

    private final JTextField tfBotToken = new JTextField();
    private final JTextField tfBotPrefix = new JTextField();
    private final JTextField tfOwnerID = new JTextField();
    private final JTextField tfOwnerName = new JTextField();
    private final JTextField tfMongoURI = new JTextField();
    private final JTextField tfMongoDBName = new JTextField();
    private final JTextField tfOAIToken = new JTextField();
    private final JCheckBox cbOAI = new JCheckBox("OpenRouter / OAI enabled");
    private final JTextField tfCDNURL = new JTextField();
    private final JCheckBox cbMFA = new JCheckBox("Require MFA");
    private final JTextField tfS3Key = new JTextField();
    private final JTextField tfS3Secret = new JTextField();
    private final JTextField tfAPIURL = new JTextField();
    private final JCheckBox cbConnectDiscord = new JCheckBox("Connect to Discord");
    private final JCheckBox cbPublic = new JCheckBox("Public on internet");
    private final JTextField tfIssuesURL = new JTextField();
    private final JTextField tfAPIToken = new JTextField();
    private final JComboBox<String> cbLogLevel = new JComboBox<>();
    private final JCheckBox cbANSILog = new JCheckBox("ANSI log file");
    private final JTextField tfFNAPIKey = new JTextField();
    private final JCheckBox cbFNCommands = new JCheckBox("FN commands");
    private final JTextField tfMongoDashURI = new JTextField();
    private final JTextField tfSpotifyID = new JTextField();
    private final JTextField tfSpotifySecret = new JTextField();
    private final JTextField tfAuthSecret = new JTextField();

    private final JTextField tfTotalGuildsDSGD = new JTextField();
    private final JTextField tfTotalUsersDSGD = new JTextField();
    private final JTextField tfTotalChannels = new JTextField();
    private final JTextField tfTotalRoles = new JTextField();
    private final JTextField tfTotalMessages = new JTextField();
    private final JTextField tfTotalStars = new JTextField();
    private final JTextField tfTotalRRoles = new JTextField();
    private final JTextField tfTotalUsersDB = new JTextField();
    private final JTextField tfTotalGuildsDB = new JTextField();
    private final JTable tblGuildStats;

    private final JComboBox<String> cmGuildSelect = new JComboBox<>();
    private final JComboBox<String> cmChannelSelect = new JComboBox<>();
    private final JTextArea taMessageBox = new JTextArea(6, 40);
    private final JTextField tfVersion = new JTextField(12);

    private boolean configLoadedOnce = false;

    public SimpleBotWindow(String title) {
        frame = new JFrame(title);
        try {
            frame.setIconImage(new ImageIcon(Bot.class.getResource("sunglasses_logo.png")).getImage());
        } catch (Exception ignored) {
            // no icon
        }
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        logArea.setEditable(false);
        logArea.setBackground(Color.BLACK);
        logArea.setForeground(Color.GREEN);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        ((DefaultCaret) logArea.getCaret()).setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);

        String[] guildColumns = {"ID", "Name", "Owner Name (ID)", "Members", "Channels", "Tags"};
        tblGuildStats = new JTable(new DefaultTableModel(guildColumns, 0)) {
            @Override
            public boolean editCellAt(int row, int column, EventObject e) {
                return false;
            }
        };
        tblGuildStats.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tblGuildStats.setShowGrid(true);

        for (LogLevel level : LogLevel.values()) {
            cbLogLevel.addItem(level.name());
        }
        tfOwnerName.setEditable(false);
        setStatsFieldsEditable(false);

        cbConnected.setEnabled(false);
        cbActive.setEnabled(false);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton restart = new JButton("Restart");
        restart.addActionListener(e -> GeneralUtils.restartBot());
        JButton stop = new JButton("Stop");
        stop.addActionListener(e -> GeneralUtils.stopBot());
        top.add(restart);
        top.add(stop);
        top.add(uptimeLabel);
        top.add(cbConnected);
        top.add(cbActive);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Log", new JScrollPane(logArea));
        tabs.addTab("Config", buildConfigPanel());
        tabs.addTab("Actions", buildActionsPanel());
        tabs.addTab("Bot Statistics", buildBotStatsPanel());
        tabs.addTab("Guild Statistics", buildGuildStatsPanel());
        tabs.addTab("Messages", buildMessagesPanel());
        tabs.addTab("Thread Monitor", new ThreadMonitorPanel());

        tabs.addChangeListener(e -> {
            if (!configLoadedOnce && tabs.getSelectedIndex() == 1) {
                updateConfigScreen();
                configLoadedOnce = true;
                lbConfigStatus.setText("Loaded previous config");
            }
        });

        boolean connect = Bot.config != null && Bot.config.connect;
        // Disable Discord-dependent tabs when not connecting (Bot Statistics=3, Guild Statistics=4, Messages=5)
        tabs.setEnabledAt(3, connect);
        tabs.setEnabledAt(4, connect);
        tabs.setEnabledAt(5, connect);

        JPanel root = new JPanel(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        root.add(tabs, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.setPreferredSize(new Dimension(1100, 740));
        frame.pack();
        frame.setLocationRelativeTo(null);

        new javax.swing.Timer(1000, e -> refreshStatusAndStats()).start();
    }

    private JPanel buildConfigPanel() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1;

        int row = 0;
        row = addConfigRow(form, gbc, row, "Bot Token", tfBotToken);
        row = addConfigRow(form, gbc, row, "Bot Prefix", tfBotPrefix);
        row = addConfigRow(form, gbc, row, "Owner ID", tfOwnerID);
        row = addConfigRow(form, gbc, row, "Owner Name", tfOwnerName);
        row = addConfigRow(form, gbc, row, "Auth / JWT Secret", tfAuthSecret);
        row = addConfigRow(form, gbc, row, "Mongo URI", tfMongoURI);
        row = addConfigRow(form, gbc, row, "Mongo DB Name", tfMongoDBName);
        row = addConfigRow(form, gbc, row, "Mongo Dash URI", tfMongoDashURI);
        row = addConfigRow(form, gbc, row, "OpenRouter Token", tfOAIToken);
        gbc.gridx = 0;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        form.add(cbOAI, gbc);
        gbc.gridwidth = 1;
        row = addConfigRow(form, gbc, row, "CDN URL", tfCDNURL);
        row = addConfigRow(form, gbc, row, "API URL", tfAPIURL);
        row = addConfigRow(form, gbc, row, "API Bearer", tfAPIToken);
        gbc.gridx = 0;
        gbc.gridy = row;
        form.add(new JLabel(" "), gbc);
        gbc.gridx = 1;
        JButton resetApi = new JButton("Reset API Token");
        resetApi.addActionListener(e -> tfAPIToken.setText(HashingUtil.getNextSalt(48)));
        form.add(resetApi, gbc);
        row++;
        row = addConfigRow(form, gbc, row, "Issues URL", tfIssuesURL);
        row = addConfigRow(form, gbc, row, "S3 Key", tfS3Key);
        row = addConfigRow(form, gbc, row, "S3 Secret", tfS3Secret);
        row = addConfigRow(form, gbc, row, "Spotify Client ID", tfSpotifyID);
        row = addConfigRow(form, gbc, row, "Spotify Secret", tfSpotifySecret);
        row = addConfigRow(form, gbc, row, "FN API Key", tfFNAPIKey);
        row = addConfigRow(form, gbc, row, "Log Level", cbLogLevel);

        gbc.gridx = 0;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        form.add(cbMFA, gbc);
        gbc.gridy = row++;
        form.add(cbConnectDiscord, gbc);
        gbc.gridy = row++;
        form.add(cbPublic, gbc);
        gbc.gridy = row++;
        form.add(cbANSILog, gbc);
        gbc.gridy = row++;
        form.add(cbFNCommands, gbc);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton save = new JButton("Save Config");
        JButton loadFile = new JButton("Load From File");
        JButton saveBak = new JButton("Save Backup");
        JButton loadBak = new JButton("Load Backup");
        JButton fullEditor = new JButton("Full Config Editor");
        save.addActionListener(e -> {
            setRunningConfig();
            saveConfig();
            updateConfigScreen();
            lbConfigStatus.setText("Updated running config and saved to coolbot.cfg (restart if token/db changed)");
        });
        loadFile.addActionListener(e -> {
            loadConfig();
            updateConfigScreen();
            lbConfigStatus.setText("Loaded config from file (restart if token/db changed)");
        });
        saveBak.addActionListener(e -> {
            saveConfig(".bak");
            updateConfigScreen();
            lbConfigStatus.setText("Saved backup as coolbot.cfg.bak");
        });
        loadBak.addActionListener(e -> {
            loadConfig(".bak");
            updateConfigScreen();
            lbConfigStatus.setText("Loaded coolbot.cfg.bak (restart if token/db changed)");
        });
        fullEditor.addActionListener(e -> {
            BotConfigEditorDialog dlg = new BotConfigEditorDialog(frame);
            dlg.setVisible(true);
            updateConfigScreen();
        });
        buttons.add(save);
        buttons.add(loadFile);
        buttons.add(saveBak);
        buttons.add(loadBak);
        buttons.add(fullEditor);

        JPanel wrap = new JPanel(new BorderLayout(8, 8));
        wrap.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        wrap.add(new JScrollPane(form), BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.add(buttons, BorderLayout.NORTH);
        south.add(lbConfigStatus, BorderLayout.SOUTH);
        wrap.add(south, BorderLayout.SOUTH);
        return wrap;
    }

    private JPanel buildActionsPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JButton shutdownJda = new JButton("Shutdown JDA");
        shutdownJda.addActionListener(e -> {
            if (Bot.jda == null) {
                JOptionPane.showMessageDialog(frame, "JDA is not running.");
                return;
            }
            Log.info("JDA Shutdown started");
            Bot.jda.shutdown();
            try {
                if (Bot.jda.awaitShutdown()) {
                    Log.info("Shutdown complete!");
                    JOptionPane.showMessageDialog(frame, "The JDA has been shutdown successfully!");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(ex);
            }
        });

        JButton startupJda = new JButton("Startup JDA");
        startupJda.addActionListener(e -> {
            if (Bot.jda == null) {
                Bot.jda = Bot.createJDA();
                JOptionPane.showMessageDialog(frame, "New JDA created and replaced!");
                return;
            }
            if (!Bot.jda.getStatus().equals(JDA.Status.SHUTDOWN)) {
                JOptionPane.showMessageDialog(frame, "You must first shutdown the JDA before attempting to start a new one!");
            } else {
                Bot.jda = Bot.createJDA();
                JOptionPane.showMessageDialog(frame, "New JDA created and replaced!");
            }
        });

        JButton exportCommands = new JButton("Export Command JSON");
        exportCommands.addActionListener(e -> {
            if (Bot.config != null && Bot.config.connect && Bot.globalInteractionsManager != null) {
                List<CommandExportData> data = new ArrayList<>();
                Bot.globalInteractionsManager.slashCommandHandler.getCommands()
                        .forEach(command -> data.add(new CommandExportData(command)));
                boolean success = FileUtils.writeToJson("command_export.json", data);
                JOptionPane.showMessageDialog(frame, "The operation " + (success ? "was completed" : "failed"));
            } else {
                JOptionPane.showMessageDialog(frame, "Discord connect / interactions manager not available.");
            }
        });

        JButton fixGuilds = new JButton("Fix Guild Configs");
        fixGuilds.addActionListener(e -> {
            int updateTotal = fixGuildConfigs();
            JOptionPane.showMessageDialog(frame, "Complete! Updated " + updateTotal + " fields.");
        });

        JButton debug = new JButton("Debug UI");
        debug.addActionListener(e -> new DebugUI().setVisible(true));

        JPanel updateRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
        updateRow.add(new JLabel("Version:"));
        updateRow.add(tfVersion);
        JButton doUpdate = new JButton("Do Update");
        doUpdate.addActionListener(e -> {
            boolean ok = UpdateUtils.downloadUpdaterJAR() && UpdateUtils.downloadUpdatedJAR(tfVersion.getText());
            if (ok) {
                UpdateUtils.doUpdate(tfVersion.getText());
            } else {
                JOptionPane.showMessageDialog(frame, "Error! Canceling update");
            }
        });
        updateRow.add(doUpdate);

        panel.add(shutdownJda);
        panel.add(startupJda);
        panel.add(exportCommands);
        panel.add(fixGuilds);
        panel.add(debug);
        panel.add(updateRow);
        return panel;
    }

    private JPanel buildBotStatsPanel() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1;
        int row = 0;
        row = addConfigRow(form, gbc, row, "Total Guilds (Discord)", tfTotalGuildsDSGD);
        row = addConfigRow(form, gbc, row, "Total Guilds (DB)", tfTotalGuildsDB);
        row = addConfigRow(form, gbc, row, "Total Users (Discord)", tfTotalUsersDSGD);
        row = addConfigRow(form, gbc, row, "Total Users (DB)", tfTotalUsersDB);
        row = addConfigRow(form, gbc, row, "Total Channels", tfTotalChannels);
        row = addConfigRow(form, gbc, row, "Total Roles", tfTotalRoles);
        row = addConfigRow(form, gbc, row, "Total Cached Messages", tfTotalMessages);
        row = addConfigRow(form, gbc, row, "Total Starred Messages", tfTotalStars);
        addConfigRow(form, gbc, row, "Total Reaction Roles", tfTotalRRoles);

        JPanel wrap = new JPanel(new BorderLayout(8, 8));
        wrap.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        wrap.add(form, BorderLayout.NORTH);
        wrap.add(lbLastUpdated, BorderLayout.SOUTH);
        return wrap;
    }

    private JPanel buildGuildStatsPanel() {
        JPanel wrap = new JPanel(new BorderLayout(8, 8));
        wrap.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        wrap.add(new JScrollPane(tblGuildStats), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton edit = new JButton("Edit Guild Config");
        JButton editJson = new JButton("Edit Guild Config (JSON)");
        edit.addActionListener(e -> openGuildEditor(false));
        editJson.addActionListener(e -> openGuildEditor(true));
        buttons.add(edit);
        buttons.add(editJson);
        wrap.add(buttons, BorderLayout.SOUTH);
        return wrap;
    }

    private JPanel buildMessagesPanel() {
        JPanel wrap = new JPanel(new BorderLayout(8, 8));
        wrap.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton refresh = new JButton("Refresh Guilds");
        refresh.addActionListener(e -> refreshGuildCombo());
        top.add(refresh);
        top.add(new JLabel("Guild:"));
        top.add(cmGuildSelect);
        top.add(new JLabel("Channel:"));
        top.add(cmChannelSelect);

        cmChannelSelect.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                refreshChannelCombo();
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });

        JButton send = new JButton("Send Message");
        send.addActionListener(e -> sendGuiMessage());

        wrap.add(top, BorderLayout.NORTH);
        wrap.add(new JScrollPane(taMessageBox), BorderLayout.CENTER);
        wrap.add(send, BorderLayout.SOUTH);
        return wrap;
    }

    private void openGuildEditor(boolean jsonOnly) {
        try {
            int row = tblGuildStats.getSelectedRow();
            if (row < 0) {
                JOptionPane.showMessageDialog(frame, "Select a guild row first.");
                return;
            }
            if (Bot.jda == null) {
                JOptionPane.showMessageDialog(frame, "JDA is not connected.");
                return;
            }
            String guildId = String.valueOf(tblGuildStats.getValueAt(row, 0));
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                JOptionPane.showMessageDialog(frame, "Guild not found in JDA cache: " + guildId);
                return;
            }
            GuildUI guildUI = new GuildUI(guild, jsonOnly);
            guildUI.setVisible(true);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            JOptionPane.showMessageDialog(frame, "There was an error with the config.\n" + ex.getClass().getName());
        }
    }

    private void refreshGuildCombo() {
        if (Bot.jda == null) {
            JOptionPane.showMessageDialog(frame, "JDA is not connected.");
            return;
        }
        List<String> guildList = new ArrayList<>();
        for (Guild guild : Bot.jda.getGuilds()) {
            guildList.add(guild.getName() + ":" + guild.getId());
        }
        cmGuildSelect.setModel(new DefaultComboBoxModel<>(guildList.toArray(new String[0])));
    }

    private void refreshChannelCombo() {
        try {
            Object selected = cmGuildSelect.getSelectedItem();
            if (selected == null || Bot.jda == null) {
                throw new IllegalStateException("No guild selected");
            }
            Guild guild = Bot.jda.getGuildById(selected.toString().split(":")[1]);
            List<String> channelList = new ArrayList<>();
            if (guild != null) {
                for (GuildChannel channel : guild.getChannels()) {
                    if (channel.getType().equals(ChannelType.TEXT)) {
                        channelList.add(channel.getName() + ":" + channel.getId());
                    }
                }
            }
            cmChannelSelect.setModel(new DefaultComboBoxModel<>(channelList.toArray(new String[0])));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(frame, "There was a failure loading the channel list. Have you selected a guild?\n" + ex.getClass().getName());
        }
    }

    private void sendGuiMessage() {
        try {
            String[] guildSplit = String.valueOf(cmGuildSelect.getSelectedItem()).split(":");
            String[] channelSplit = String.valueOf(cmChannelSelect.getSelectedItem()).split(":");
            logInfo("Attempting to send message to channel " + channelSplit[0] + " in guild " + guildSplit[0] + " from gui");
            Bot.jda.getGuildById(guildSplit[1])
                    .getTextChannelById(channelSplit[1])
                    .sendMessage(taMessageBox.getText()).queue();
            taMessageBox.setText("");
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            JOptionPane.showMessageDialog(frame, "There was a failure sending the message.\n" + ex.getClass().getName());
        }
    }

    private void updateConfigScreen() {
        if (Bot.config == null) {
            return;
        }
        tfBotToken.setText(nullToEmpty(Bot.config.getToken()));
        tfBotPrefix.setText(nullToEmpty(Bot.config.getPrefix()));
        tfOwnerID.setText(nullToEmpty(Bot.config.getOwnerID()));
        if (Bot.jda != null) {
            User owner = Bot.jda.getUserById(Bot.config.getOwnerID());
            tfOwnerName.setText(owner != null ? owner.getEffectiveName() : "Name lookup failed");
        } else {
            tfOwnerName.setText("Not connected to Discord!");
        }
        tfAuthSecret.setText(nullToEmpty(Bot.config.getJWTSecret()));
        tfMongoURI.setText(nullToEmpty(Bot.config.getDatabaseURL()));
        tfMongoDBName.setText(nullToEmpty(Bot.config.getDatabaseName()));
        tfOAIToken.setText(nullToEmpty(Bot.config.getOpenRouterAPIKey()));
        cbOAI.setSelected(Bot.config.isOAI());
        tfCDNURL.setText(nullToEmpty(Bot.config.getCdnURL()));
        tfAPIURL.setText(nullToEmpty(Bot.config.apiURL));
        cbMFA.setSelected(Bot.config.isDoMFA());
        if (Bot.config.getS3Config() != null) {
            tfS3Key.setText(nullToEmpty(Bot.config.getS3Config().getS3_KEY()));
            tfS3Secret.setText(nullToEmpty(Bot.config.getS3Config().getS3_SECRET()));
        }
        cbConnectDiscord.setSelected(Bot.config.connect);
        cbPublic.setSelected(Bot.config.isPublicOnInternet);
        tfIssuesURL.setText(nullToEmpty(Bot.config.issuesURL));
        tfAPIToken.setText(nullToEmpty(Bot.config.getAPIBearer()));
        if (Bot.config.getLogLevel() != null) {
            cbLogLevel.setSelectedItem(Bot.config.getLogLevel().toString());
        }
        cbANSILog.setSelected(Bot.config.isAnsiLogFile());
        cbFNCommands.setSelected(Bot.config.isFnCommands());
        tfFNAPIKey.setText(nullToEmpty(Bot.config.getFNAPIKey()));
        tfMongoDashURI.setText(nullToEmpty(Bot.config.getDashMongoURI()));
        tfSpotifyID.setText(nullToEmpty(Bot.config.getSpotifyClientId()));
        tfSpotifySecret.setText(nullToEmpty(Bot.config.getSpotifyClientSecret()));
    }

    private void setRunningConfig() {
        Bot.config.setToken(tfBotToken.getText());
        Bot.config.setPrefix(tfBotPrefix.getText());
        Bot.config.setOwnerID(tfOwnerID.getText());
        Bot.config.setDatabaseURL(tfMongoURI.getText());
        Bot.config.setDatabaseName(tfMongoDBName.getText());
        Bot.config.setOpenRouterAPIKey(tfOAIToken.getText());
        Bot.config.setOAI(cbOAI.isSelected());
        Bot.config.setCdnURL(tfCDNURL.getText());
        Bot.config.apiURL = tfAPIURL.getText();
        Bot.config.setDoMFA(cbMFA.isSelected());
        Bot.config.setS3Config(S3Config.merge(
                Bot.config.getS3Config(),
                new S3Config(tfS3Key.getText(), tfS3Secret.getText())));
        Bot.config.connect = cbConnectDiscord.isSelected();
        Bot.config.isPublicOnInternet = cbPublic.isSelected();
        Bot.config.issuesURL = tfIssuesURL.getText();
        Bot.config.setAPIBearer(tfAPIToken.getText());
        Object level = cbLogLevel.getSelectedItem();
        if (level != null) {
            Bot.config.setLogLevel(LogLevel.valueOf(level.toString()));
        }
        Bot.config.setAnsiLogFile(cbANSILog.isSelected());
        Bot.config.setFnCommands(cbFNCommands.isSelected());
        Bot.config.setFNAPIKey(tfFNAPIKey.getText());
        Bot.config.setDashMongoURI(tfMongoDashURI.getText());
        Bot.config.setSpotifyClientSecret(tfSpotifySecret.getText());
        Bot.config.setSpotifyClientId(tfSpotifyID.getText());
        Bot.config.setJWTSecret(tfAuthSecret.getText());
    }

    private void refreshStatusAndStats() {
        RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
        uptimeLabel.setText("Up for " + GeneralUtils.getUptime(bean.getUptime()));
        try {
            cbConnected.setSelected(Bot.jda != null && Bot.jda.getStatus().equals(JDA.Status.CONNECTED));
            cbActive.setSelected(Bot.isReady);
        } catch (Exception e) {
            Log.logStackTrace(e);
        }

        int logLines = logArea.getLineCount();
        if (logLines > MAX_LOG_LINES) {
            String[] split = logArea.getText().split("\n");
            StringBuilder newLog = new StringBuilder("cut off previous log...");
            for (int i = MAX_LOG_LINES; i > 0; i--) {
                newLog.append('\n').append(split[split.length - i]);
            }
            newLog.append('\n');
            logArea.setText(newLog.toString());
        }

        boolean connect = Bot.config != null && Bot.config.connect;
        try {
            if (Math.round((float) bean.getUptime() / 1000) % 15 == 0 || bean.getUptime() < 10000) {
                Set<String> members = new HashSet<>();
                Set<String> channels = new HashSet<>();
                Set<String> roles = new HashSet<>();
                String[] guildColumns = {"ID", "Name", "Owner Name (ID)", "Members", "Channels", "Tags"};
                DefaultTableModel tableModel = new DefaultTableModel(guildColumns, 0);
                if (Bot.guildManagers != null) {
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
                        String ownerLabel = owner != null
                                ? String.format("%s (%s)", owner.getUser().getName(), owner.getId())
                                : "unknown";
                        Object[] guildRow = {
                                guild.getId(),
                                guild.getName(),
                                ownerLabel,
                                guild.getMembers().size(),
                                guild.getChannels().size(),
                                config.getTagMap() != null ? config.getTagMap().size() : 0
                        };
                        tableModel.addRow(guildRow);
                    }
                }

                tfTotalGuildsDSGD.setText(connect && Bot.guildManagers != null ? String.valueOf(Bot.guildManagers.size()) : "?");
                tfTotalGuildsDB.setText(String.valueOf(getAllDocumentsInColl("guilds").estimatedDocumentCount()));
                tfTotalChannels.setText(connect ? String.valueOf(channels.size()) : "?");
                tfTotalRoles.setText(connect ? String.valueOf(roles.size()) : "?");
                tfTotalUsersDSGD.setText(connect ? String.valueOf(members.size()) : "?");
                tfTotalUsersDB.setText(String.valueOf(getAllDocumentsInColl("users").estimatedDocumentCount()));
                tfTotalMessages.setText(String.valueOf(getAllDocumentsInColl("guildmessages").estimatedDocumentCount()));
                tfTotalStars.setText(String.valueOf(getAllDocumentsInColl("starboard").estimatedDocumentCount()));
                tfTotalRRoles.setText(String.valueOf(getAllDocumentsInColl("reactionroles").estimatedDocumentCount()));
                lbLastUpdated.setText(String.format("Last updated: %s", new SimpleDateFormat("kk:mm:ss").format(new Date())));

                DefaultTableModel currentModel = (DefaultTableModel) tblGuildStats.getModel();
                if (!tableModel.getDataVector().equals(currentModel.getDataVector())) {
                    tblGuildStats.setModel(tableModel);
                }
            }
        } catch (Exception e) {
            Log.format(LogLevel.FATAL, "Failed while updating stats table");
            Log.logStackTrace(e);
        }
    }

    private void setStatsFieldsEditable(boolean editable) {
        for (JTextField field : List.of(
                tfTotalGuildsDSGD, tfTotalUsersDSGD, tfTotalChannels, tfTotalRoles,
                tfTotalMessages, tfTotalStars, tfTotalRRoles, tfTotalUsersDB, tfTotalGuildsDB)) {
            field.setEditable(editable);
        }
    }

    private static int addConfigRow(JPanel form, GridBagConstraints gbc, int row, String label, JComponent field) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.weightx = 0;
        form.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        form.add(field, gbc);
        return row + 1;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    public JFrame getFrame() {
        return frame;
    }

    public JTextArea getLogArea() {
        return logArea;
    }

    /** Routes the bot log into this window. */
    public void attachLogging() {
        Log.attachUiLogArea(logArea, MAX_LOG_LINES);
    }
}
