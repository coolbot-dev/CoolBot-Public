package dev.coolbot.bot.gui;

import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;

import javax.swing.*;
import java.awt.*;
import java.util.Set;

/**
 * Code-built debug window (no IntelliJ .form binding).
 */
public class DebugUI extends JFrame {
    public DebugUI() {
        super("Debug UI");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel panel = new JPanel(new GridLayout(0, 1, 6, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        panel.add(logButton("Fatal (+ stack)", LogLevel.FATAL, true));
        panel.add(logButton("Error", LogLevel.ERROR, false));
        panel.add(logButton("Warn", LogLevel.WARN, false));
        panel.add(logButton("Info", LogLevel.INFO, false));
        panel.add(logButton("Debug", LogLevel.DEBUG, false));
        panel.add(logButton("Trace (+ stack)", LogLevel.TRACE, true));

        JButton threads = new JButton("Dump threads");
        threads.addActionListener(e -> {
            Set<Thread> all = Thread.getAllStackTraces().keySet();
            StringBuilder string = new StringBuilder();
            all.forEach(thread -> string.append(thread).append('\n'));
            JFrame frame = new JFrame("Threads");
            frame.setContentPane(new JScrollPane(new JTextArea(string.toString())));
            frame.setSize(480, 640);
            frame.setLocationRelativeTo(this);
            frame.setVisible(true);
        });
        panel.add(threads);

        setContentPane(panel);
        pack();
        setLocationRelativeTo(null);
    }

    private static JButton logButton(String label, LogLevel level, boolean withStack) {
        JButton button = new JButton(label);
        button.addActionListener(e -> {
            Log.format(level, "Debug Log - " + level.name());
            if (withStack) {
                Log.logStackTrace(new Exception("Debug Log - " + level.name()));
            }
        });
        return button;
    }
}
