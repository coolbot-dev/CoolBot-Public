package dev.coolbot.bot.gui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.db.dbutils.DBObjectCache;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.listeners.GuildLogListener;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import org.bson.Document;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;
import static dev.coolbot.bot.db.dbutils.GuildsUtils.updateGuildByConfigObject;

/**
 * Code-built guild config editor (no IntelliJ .form binding).
 * Saves through {@link #updateGuildByConfigObject} so Mongo and {@link DBObjectCache} stay in sync.
 */
public class GuildUI extends JDialog {
    private final Guild guild;
    private final boolean jsonOnly;
    private GuildConfig guildConfig;

    private final JTabbedPane tabbedPane = new JTabbedPane();
    private final JTextField tfGuildID = new JTextField();
    private final JTextField tfOwnerID = new JTextField();
    private final JTextField tfOwnerName = new JTextField();
    private final JSlider slVolume = new JSlider(0, 200, 100);
    private final JTextArea taJSON = new JTextArea();
    private final JPanel featuresInner = new JPanel();
    private final Map<String, JComponent> featureControls = new LinkedHashMap<>();

    private String[] textChannels = new String[]{""};
    private String[] categoryChannels = new String[]{""};
    private String[] voiceChannels = new String[]{""};
    private String[] roles = new String[]{""};

    public GuildUI(Guild guild, boolean jsonOnly) {
        super((Frame) null, true);
        this.guild = guild;
        this.jsonOnly = jsonOnly;
        this.guildConfig = findGuildByID(guild.getId());

        setTitle(guild.getName() + ":" + guild.getId());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        initChannelAndRoleLists();
        buildUi();
        loadScreen();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                dispose();
            }
        });
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);

        setMinimumSize(new Dimension(720, 560));
        pack();
        setLocationRelativeTo(null);
    }

    private void initChannelAndRoleLists() {
        List<String> tcList = new ArrayList<>();
        tcList.add("");
        for (TextChannel textChannel : guild.getTextChannels()) {
            tcList.add(textChannel.getName() + ":" + textChannel.getId());
        }
        List<String> catList = new ArrayList<>();
        catList.add("");
        for (Category category : guild.getCategories()) {
            catList.add(category.getName() + ":" + category.getId());
        }
        List<String> vcList = new ArrayList<>();
        vcList.add("");
        for (VoiceChannel voiceChannel : guild.getVoiceChannels()) {
            vcList.add(voiceChannel.getName() + ":" + voiceChannel.getId());
        }
        List<String> roleList = new ArrayList<>();
        roleList.add("");
        for (Role role : guild.getRoles()) {
            if (!role.getName().equals("@everyone")) {
                roleList.add(role.getName() + ":" + role.getId());
            }
        }
        textChannels = tcList.toArray(new String[0]);
        categoryChannels = catList.toArray(new String[0]);
        voiceChannels = vcList.toArray(new String[0]);
        roles = roleList.toArray(new String[0]);
    }

    private void buildUi() {
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        tabbedPane.addTab("General", buildGeneralPanel());
        tabbedPane.addTab("Features", buildFeaturesPanel());
        tabbedPane.addTab("Raw JSON", buildJsonPanel());

        tabbedPane.setEnabledAt(0, !jsonOnly);
        tabbedPane.setEnabledAt(1, !jsonOnly);
        tabbedPane.setEnabledAt(2, true);
        if (jsonOnly) {
            tabbedPane.setSelectedIndex(2);
        }

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton save = new JButton("Save");
        JButton cancel = new JButton("Cancel");
        save.addActionListener(e -> onOK());
        cancel.addActionListener(e -> dispose());
        buttons.add(save);
        buttons.add(cancel);
        getRootPane().setDefaultButton(save);

        content.add(tabbedPane, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
    }

    private JPanel buildGeneralPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1;

        tfGuildID.setEditable(false);
        tfOwnerName.setEditable(false);

        slVolume.setMajorTickSpacing(50);
        slVolume.setMinorTickSpacing(25);
        slVolume.setPaintLabels(true);
        slVolume.setPaintTicks(true);

        int row = 0;
        addLabeled(panel, gbc, row++, "Guild ID", tfGuildID);
        addLabeled(panel, gbc, row++, "Owner ID", tfOwnerID);
        addLabeled(panel, gbc, row++, "Owner Name", tfOwnerName);
        addLabeled(panel, gbc, row++, "Volume", slVolume);

        JButton fireLog = new JButton("Fire Log (Testing)");
        fireLog.addActionListener(e -> GuildLogListener.fireDebugLogEvent(guild));
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        panel.add(fireLog, gbc);

        gbc.gridy = row + 1;
        gbc.weighty = 1;
        panel.add(new JPanel(), gbc);
        return panel;
    }

    private JScrollPane buildFeaturesPanel() {
        featuresInner.setLayout(new BoxLayout(featuresInner, BoxLayout.Y_AXIS));
        featuresInner.setAlignmentX(Component.LEFT_ALIGNMENT);
        rebuildFeatureControls();
        JScrollPane scroll = new JScrollPane(featuresInner);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private void rebuildFeatureControls() {
        featuresInner.removeAll();
        featureControls.clear();

        for (GuildFeatureType featureType : GuildFeatureType.values()) {
            GuildFeature feature = guildConfig.getFeature(featureType);

            JLabel featLabel = new JLabel(feature.getName() + " options");
            featLabel.setFont(featLabel.getFont().deriveFont(Font.BOLD, 14f));
            featuresInner.add(leftJustify(featLabel));

            JCheckBox enabled = new JCheckBox("Enabled", feature.enabled);
            enabled.setName(featureType.name() + "-enabled");
            featureControls.put(enabled.getName(), enabled);
            featuresInner.add(leftJustify(enabled));

            for (FeatureOption option : feature.getOptions()) {
                String controlName = featureType.name() + "-" + option.name;
                JLabel optLabel = new JLabel(option.getName() + " (" + option.type + ")"
                        + (option.description != null && !option.description.isBlank() ? " — " + option.description : ""));
                featuresInner.add(leftJustify(optLabel));

                JComponent control = createOptionControl(option, controlName);
                featureControls.put(controlName, control);
                featuresInner.add(leftJustify(control));
            }

            featuresInner.add(Box.createVerticalStrut(8));
            featuresInner.add(new JSeparator());
            featuresInner.add(Box.createVerticalStrut(8));
        }
        featuresInner.revalidate();
        featuresInner.repaint();
    }

    private JComponent createOptionControl(FeatureOption option, String controlName) {
        if (option.type == OptionType.BOOLEAN) {
            JCheckBox box = new JCheckBox(option.getName(), option.asBoolean());
            box.setName(controlName);
            return box;
        }

        if (option.type == OptionType.CHANNEL || option.type == OptionType.ROLE) {
            String[] model = channelModelFor(option);
            if (option.isAllowMultiple()) {
                JList<String> list = new JList<>(model);
                list.setName(controlName);
                list.setVisibleRowCount(Math.min(6, Math.max(3, model.length)));
                list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
                List<String> selected = new ArrayList<>();
                for (String value : option.getValues()) {
                    Arrays.stream(model).filter(entry -> entry.endsWith(":" + value) || entry.equals(value))
                            .findFirst().ifPresent(selected::add);
                }
                list.setSelectedIndices(indicesOf(model, selected));
                return new JScrollPane(list);
            }
            JComboBox<String> combo = new JComboBox<>(model);
            combo.setName(controlName);
            String current = option.getValue();
            if (current != null && !current.isBlank()) {
                combo.setSelectedItem(Arrays.stream(model)
                        .filter(entry -> entry.endsWith(":" + current) || entry.equals(current))
                        .findFirst()
                        .orElse(""));
            } else {
                combo.setSelectedItem("");
            }
            return combo;
        }

        JTextField field = new JTextField(option.getValue() != null ? option.getValue() : "", 24);
        field.setName(controlName);
        if (option.isAllowMultiple() && option.getValues().size() > 1) {
            field.setText(String.join(",", option.getValues()));
        }
        return field;
    }

    private String[] channelModelFor(FeatureOption option) {
        if (option.type == OptionType.ROLE) {
            return roles;
        }
        if (option.channelType == ChannelType.VOICE) {
            return voiceChannels;
        }
        if (option.channelType == ChannelType.CATEGORY) {
            return categoryChannels;
        }
        return textChannels;
    }

    private static int[] indicesOf(String[] model, List<String> selected) {
        List<Integer> idxs = new ArrayList<>();
        for (int i = 0; i < model.length; i++) {
            if (selected.contains(model[i])) {
                idxs.add(i);
            }
        }
        return idxs.stream().mapToInt(Integer::intValue).toArray();
    }

    private JPanel buildJsonPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        taJSON.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        taJSON.setEditable(true);
        panel.add(new JScrollPane(taJSON), BorderLayout.CENTER);
        return panel;
    }

    private void loadScreen() {
        tfGuildID.setText(guild.getId());
        slVolume.setValue(guildConfig.getVolume());
        tfOwnerID.setText(guildConfig.getOwnerID() != null ? guildConfig.getOwnerID() : "");
        try {
            Member owner = guild.getMemberById(guildConfig.getOwnerID());
            tfOwnerName.setText(owner != null ? owner.getEffectiveName() : "Name lookup failed");
        } catch (Exception e) {
            tfOwnerName.setText("Name lookup failed");
        }

        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        taJSON.setText(gson.toJson(guildConfig));
        taJSON.setEditable(jsonOnly);
    }

    private void onOK() {
        try {
            if (jsonOnly) {
                saveFromJson();
            } else {
                saveFromForm();
            }
            dispose();
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            JOptionPane.showMessageDialog(this,
                    "Failed to save guild config:\n" + ex.getMessage(),
                    "Save failed",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveFromForm() {
        // Always mutate the cached instance so DBObjectCache stays coherent after write-through.
        guildConfig = findGuildByID(guild.getId());
        guildConfig.setOwnerID(tfOwnerID.getText().trim());
        guildConfig.setVolume(slVolume.getValue());

        for (Map.Entry<String, JComponent> entry : featureControls.entrySet()) {
            String[] parts = entry.getKey().split("-", 2);
            if (parts.length < 2) {
                continue;
            }
            GuildFeatureType type = GuildFeatureType.valueOf(parts[0]);
            GuildFeature feature = guildConfig.getFeature(type);
            JComponent component = unwrap(entry.getValue());

            if ("enabled".equalsIgnoreCase(parts[1]) && component instanceof JCheckBox checkBox) {
                feature.enabled = checkBox.isSelected();
                guildConfig.updateFeature(feature, false);
                continue;
            }

            FeatureOption option = feature.getOption(parts[1]);
            if (option == null || "unknown".equalsIgnoreCase(option.name)) {
                continue;
            }
            applyControlToOption(component, option);
            feature.setOption(option);
            guildConfig.updateFeature(feature, false);
        }

        persistGuildConfig(guildConfig);
    }

    private void saveFromJson() {
        GuildConfig parsed = GsonUtils.getGson().fromJson(taJSON.getText(), GuildConfig.class);
        if (parsed == null || parsed.getGuildID() == null || parsed.getGuildID().isBlank()) {
            throw new IllegalArgumentException("JSON must include a valid guild snowflakeID / guild id");
        }
        if (!guild.getId().equals(parsed.getGuildID()) && !guild.getId().equals(parsed.snowflakeID)) {
            throw new IllegalArgumentException("JSON guild id does not match this guild");
        }

        GuildConfig cached = findGuildByID(guild.getId());
        Document snapshot = cached.persistedSnapshot();
        if (snapshot != null && parsed.persistedSnapshot() == null) {
            parsed.capturePersistedSnapshot(snapshot);
        }
        persistGuildConfig(parsed);
    }

    /**
     * Writes to Mongo via {@link #updateGuildByConfigObject} (write-through into {@link DBObjectCache}).
     */
    private void persistGuildConfig(GuildConfig config) {
        updateGuildByConfigObject(config);
        // Defensive: ensure the live cache entry matches what we just saved.
        GuildConfig refreshed = findGuildByID(config.getGuildID() != null ? config.getGuildID() : guild.getId());
        DBObjectCache.put("guilds", refreshed);
        this.guildConfig = refreshed;
    }

    private static void applyControlToOption(JComponent component, FeatureOption option) {
        if (component instanceof JCheckBox checkBox) {
            option.setValue(Boolean.toString(checkBox.isSelected()));
            return;
        }
        if (component instanceof JComboBox<?> combo) {
            Object selected = combo.getSelectedItem();
            option.setValue(selected == null ? "" : idFromLabeled(selected.toString()));
            return;
        }
        if (component instanceof JList<?> list) {
            List<String> values = new ArrayList<>();
            for (Object value : list.getSelectedValuesList()) {
                String id = idFromLabeled(String.valueOf(value));
                if (!id.isBlank()) {
                    values.add(id);
                }
            }
            option.setValue(values.toArray(new String[0]));
            return;
        }
        if (component instanceof JTextField field) {
            String text = field.getText() != null ? field.getText().trim() : "";
            if (option.isAllowMultiple() && text.contains(",")) {
                String[] parts = Arrays.stream(text.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toArray(String[]::new);
                option.setValue(parts);
            } else {
                option.setValue(text);
            }
        }
    }

    private static JComponent unwrap(JComponent component) {
        if (component instanceof JScrollPane scroll) {
            Component view = scroll.getViewport().getView();
            if (view instanceof JComponent jc) {
                return jc;
            }
        }
        return component;
    }

    private static String idFromLabeled(String labeled) {
        if (labeled == null || labeled.isBlank()) {
            return "";
        }
        int idx = labeled.lastIndexOf(':');
        if (idx < 0 || idx == labeled.length() - 1) {
            return labeled;
        }
        return labeled.substring(idx + 1);
    }

    private static void addLabeled(JPanel panel, GridBagConstraints gbc, int row, String label, JComponent field) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.weightx = 0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        panel.add(field, gbc);
    }

    private static Component leftJustify(JComponent component) {
        Box box = Box.createHorizontalBox();
        box.add(component);
        box.add(Box.createHorizontalGlue());
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        return box;
    }
}
