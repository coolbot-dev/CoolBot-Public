package dev.coolbot.bot.gui;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotConfig;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.S3Config;
import dev.coolbot.bot.utils.ConfigUtils;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A dialog that dynamically builds a config form from BotConfig using reflection.
 * All getters/setters are discovered and rendered as appropriate controls (text field, checkbox, combo, etc.).
 * Special handling for S3Config (nested panel), vars (table), and List&lt;String&gt; (textarea, one item per line).
 */
public class BotConfigEditorDialog extends JDialog {

    private final BotConfig config;
    private final List<PropertyRow> propertyRows = new ArrayList<>();
    private JPanel s3Panel;
    private JTextField s3KeyField;
    private JTextField s3SecretField;
    private JTable varsTable;
    private JTextArea additionalTokensArea;
    private JTextArea websocketOriginsArea;

    public BotConfigEditorDialog(Frame owner) {
        super(owner, "Bot config (all options)", true);
        this.config = Bot.config;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        buildForm();
        pack();
        setLocationRelativeTo(owner);
    }

    private void buildForm() {
        JPanel main = new JPanel(new BorderLayout(8, 8));
        main.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel formPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 4, 2, 4);
        gbc.anchor = GridBagConstraints.NORTHWEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1;

        Method[] methods = BotConfig.class.getMethods();
        Set<String> handled = new HashSet<>();

        for (Method getter : methods) {
            String name = getter.getName();
            if (getter.getParameterCount() != 0) continue;
            Class<?> returnType = getter.getReturnType();
            String prop;
            if (name.startsWith("get") && !name.equals("getClass")) {
                prop = propertyNameFromGetter(name, 3);
            } else if (name.startsWith("is") && name.length() > 2 && (returnType == boolean.class || returnType == Boolean.class)) {
                prop = propertyNameFromGetter(name, 2);
            } else {
                continue;
            }
            if (prop == null) continue;

            // Skip vars, S3Config, additionalTokens, websocketAllowedOrigins – handled below
            if (prop.equals("var") || prop.equals("vars") || prop.equals("s3Config") || prop.equals("additionalTokens")
                || prop.equals("websocketAllowedOrigins")) continue;

            Method setter = findSetter(BotConfig.class, prop, returnType);
            boolean readOnly = (setter == null);

            try {
                Object value = getter.invoke(config);
                JComponent control = createControl(returnType, value, readOnly);
                if (control == null) continue;
                addRow(formPanel, gbc, labelFor(prop), control);
                propertyRows.add(new PropertyRow(prop, getter, setter, control, returnType, null));
                handled.add(prop);
            } catch (Exception e) {
                // skip this property
            }
        }

        // Add public fields that don't have getters (e.g. apiURL, connect, issuesURL, isPublicOnInternet)
        for (Field field : BotConfig.class.getDeclaredFields()) {
            if (!Modifier.isPublic(field.getModifiers()) || Modifier.isStatic(field.getModifiers())) continue;
            String prop = field.getName();
            if (handled.contains(prop)) continue;
            if (prop.equals("S3Config") || prop.equals("vars")) continue; // handled below
            try {
                field.setAccessible(true);
                Object value = field.get(config);
                Class<?> type = field.getType();
                JComponent control = createControl(type, value, false);
                if (control == null) continue;
                addRow(formPanel, gbc, labelFor(prop), control);
                propertyRows.add(new PropertyRow(prop, null, null, control, type, field));
                handled.add(prop);
            } catch (Exception ignored) { }
        }

        // S3Config (nested)
        gbc.gridwidth = 2;
        formPanel.add(new JLabel("S3 Config"), gbc);
        gbc.gridy++;
        s3Panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        s3Panel.add(new JLabel("Key:"));
        s3KeyField = new JTextField(20);
        s3Panel.add(s3KeyField);
        s3Panel.add(new JLabel("Secret:"));
        s3SecretField = new JTextField(20);
        s3Panel.add(s3SecretField);
        formPanel.add(s3Panel, gbc);
        gbc.gridy++;
        gbc.gridwidth = 1;
        loadS3();

        // Vars (VarType -> value table)
        addRow(formPanel, gbc, "Bot vars (VarType → value)", null);
        gbc.gridy++;
        String[] colNames = { "VarType", "Value" };
        DefaultTableModel varsModel = new DefaultTableModel(colNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 1;
            }
        };
        for (BotVar.VarType type : BotVar.VarType.values()) {
            BotVar v = config.getVar(type);
            varsModel.addRow(new Object[] { type.name(), v != null ? String.valueOf(v.getValue()) : "" });
        }
        varsTable = new JTable(varsModel);
        varsTable.getColumnModel().getColumn(0).setPreferredWidth(180);
        varsTable.getColumnModel().getColumn(1).setPreferredWidth(220);
        gbc.gridwidth = 2;
        gbc.weighty = 0;
        formPanel.add(new JScrollPane(varsTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER), gbc);
        gbc.gridy++;
        gbc.gridwidth = 1;

        // Additional tokens (one per line)
        addRow(formPanel, gbc, "Additional tokens (one per line)", null);
        gbc.gridy++;
        additionalTokensArea = new JTextArea(3, 40);
        additionalTokensArea.setLineWrap(false);
        gbc.gridwidth = 2;
        formPanel.add(new JScrollPane(additionalTokensArea), gbc);
        gbc.gridy++;
        gbc.gridwidth = 1;
        loadAdditionalTokens();

        // WebSocket allowed origins
        addRow(formPanel, gbc, "WebSocket allowed origins (one per line)", null);
        gbc.gridy++;
        websocketOriginsArea = new JTextArea(3, 40);
        websocketOriginsArea.setLineWrap(false);
        gbc.gridwidth = 2;
        formPanel.add(new JScrollPane(websocketOriginsArea), gbc);
        gbc.gridy++;
        gbc.gridwidth = 1;
        loadWebsocketOrigins();

        gbc.weighty = 1;
        formPanel.add(new JPanel(), gbc);

        JScrollPane scroll = new JScrollPane(formPanel);
        scroll.setBorder(null);
        main.add(scroll, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton loadBtn = new JButton("Load from config");
        loadBtn.addActionListener(e -> loadFromConfig());
        JButton saveBtn = new JButton("Save to config");
        saveBtn.addActionListener(e -> saveToConfig());
        JButton closeBtn = new JButton("Close");
        closeBtn.addActionListener(e -> dispose());
        buttons.add(loadBtn);
        buttons.add(saveBtn);
        buttons.add(closeBtn);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        setMinimumSize(new Dimension(520, 520));
    }

    private static String propertyNameFromGetter(String getterName, int prefixLen) {
        if (getterName.length() <= prefixLen) return null;
        String rest = getterName.substring(prefixLen);
        if (rest.isEmpty()) return null;
        return rest.substring(0, 1).toLowerCase(Locale.ROOT) + rest.substring(1);
    }

    private static Method findSetter(Class<?> clazz, String propName, Class<?> paramType) {
        String setterName = "set" + propName.substring(0, 1).toUpperCase(Locale.ROOT) + propName.substring(1);
        try {
            return clazz.getMethod(setterName, paramType);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static String labelFor(String prop) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < prop.length(); i++) {
            char c = prop.charAt(i);
            if (i > 0 && Character.isUpperCase(c)) sb.append(' ');
            sb.append(i == 0 ? Character.toUpperCase(c) : c);
        }
        return sb.toString().replace("Oai", "OAI").replace(" Api ", " API ").replace("Mfa", "MFA")
            .replace(" Uri", " URI").replace(" Url", " URL").replace("Cdn", "CDN");
    }

    private JComponent createControl(Class<?> type, Object value, boolean readOnly) {
        if (type == String.class) {
            JTextField tf = new JTextField(30);
            tf.setText(value != null ? value.toString() : "");
            tf.setEditable(!readOnly);
            return tf;
        }
        if (type == boolean.class || type == Boolean.class) {
            JCheckBox cb = new JCheckBox();
            cb.setSelected(Boolean.TRUE.equals(value));
            cb.setEnabled(!readOnly);
            return cb;
        }
        if (type.isEnum()) {
            @SuppressWarnings("unchecked")
            Class<? extends Enum<?>> enumClass = (Class<? extends Enum<?>>) type;
            Object[] constants = enumClass.getEnumConstants();
            JComboBox<Object> combo = new JComboBox<>(constants);
            if (value != null) combo.setSelectedItem(value);
            combo.setEnabled(!readOnly);
            return combo;
        }
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            JTextField tf = new JTextField(12);
            tf.setText(value != null ? value.toString() : "0");
            tf.setEditable(!readOnly);
            return tf;
        }
        // Fallback: show as text
        JTextField tf = new JTextField(30);
        tf.setText(value != null ? value.toString() : "");
        tf.setEditable(false);
        return tf;
    }

    private void addRow(JPanel form, GridBagConstraints gbc, String label, JComponent control) {
        gbc.gridx = 0;
        gbc.weightx = 0;
        form.add(new JLabel(label + ":"), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        if (control != null) form.add(control, gbc);
        gbc.gridy++;
    }

    private void loadS3() {
        S3Config s3 = config.getS3Config();
        if (s3 != null) {
            s3KeyField.setText(s3.getS3_KEY() != null ? s3.getS3_KEY() : "");
            s3SecretField.setText(s3.getS3_SECRET() != null ? s3.getS3_SECRET() : "");
        }
    }

    private void loadAdditionalTokens() {
        List<String> list = config.getAdditionalTokens();
        additionalTokensArea.setText(list != null ? String.join("\n", list) : "");
    }

    private void loadWebsocketOrigins() {
        List<String> list = config.getWebsocketAllowedOrigins();
        websocketOriginsArea.setText(list != null ? String.join("\n", list) : "");
    }

    private void loadFromConfig() {
        for (PropertyRow row : propertyRows) {
            try {
                Object value = row.getter != null ? row.getter.invoke(config) : (row.field != null ? row.field.get(config) : null);
                applyValueToControl(row.control, row.type, value);
            } catch (Exception ignored) { }
        }
        loadS3();
        for (int i = 0; i < BotVar.VarType.values().length; i++) {
            BotVar.VarType type = BotVar.VarType.values()[i];
            BotVar v = config.getVar(type);
            varsTable.getModel().setValueAt(v != null ? String.valueOf(v.getValue()) : "", i, 1);
        }
        loadAdditionalTokens();
        loadWebsocketOrigins();
    }

    private static void applyValueToControl(JComponent control, Class<?> type, Object value) {
        if (control instanceof JTextField tf) {
            tf.setText(value != null ? value.toString() : "");
        } else if (control instanceof JCheckBox cb) {
            cb.setSelected(value != null && Boolean.TRUE.equals(value));
        } else if (control instanceof JComboBox<?> combo) {
            combo.setSelectedItem(value);
        }
    }

    private void saveToConfig() {
        for (PropertyRow row : propertyRows) {
            try {
                Object value = readValueFromControl(row.control, row.type);
                if (row.setter != null) {
                    row.setter.invoke(config, value);
                } else if (row.field != null) {
                    row.field.set(config, value);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Error saving " + row.propName + ": " + ex.getMessage());
                return;
            }
        }
        config.setS3Config(S3Config.merge(
                config.getS3Config(),
                new S3Config(s3KeyField.getText(), s3SecretField.getText())));
        for (int i = 0; i < varsTable.getRowCount(); i++) {
            String typeName = (String) varsTable.getModel().getValueAt(i, 0);
            String val = (String) varsTable.getModel().getValueAt(i, 1);
            try {
                BotVar.VarType type = BotVar.VarType.valueOf(typeName);
                config.setVar(new BotVar(type, val != null ? val : ""));
            } catch (Exception ignored) { }
        }
        List<String> additional = Arrays.stream(additionalTokensArea.getText().split("\n"))
            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
        config.setAdditionalTokens(additional);
        List<String> origins = Arrays.stream(websocketOriginsArea.getText().split("\n"))
            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
        config.setWebsocketAllowedOrigins(origins);
        ConfigUtils.saveConfig();
        JOptionPane.showMessageDialog(this, "Config saved to coolbot.cfg. Restart the bot if you changed token, database, or connect settings.");
    }

    private static Object readValueFromControl(JComponent control, Class<?> type) {
        if (control instanceof JTextField tf) {
            String text = tf.getText();
            if (type == int.class || type == Integer.class) return Integer.parseInt(text.trim().isEmpty() ? "0" : text.trim());
            if (type == long.class || type == Long.class) return Long.parseLong(text.trim().isEmpty() ? "0" : text.trim());
            return text;
        }
        if (control instanceof JCheckBox cb) return cb.isSelected();
        if (control instanceof JComboBox<?> combo) return combo.getSelectedItem();
        return null;
    }

    private static final class PropertyRow {
        final String propName;
        final Method getter;
        final Method setter;
        final JComponent control;
        final Class<?> type;
        final Field field;

        PropertyRow(String propName, Method getter, Method setter, JComponent control, Class<?> type, Field field) {
            this.propName = propName;
            this.getter = getter;
            this.setter = setter;
            this.control = control;
            this.type = type;
            this.field = field;
        }
    }
}
