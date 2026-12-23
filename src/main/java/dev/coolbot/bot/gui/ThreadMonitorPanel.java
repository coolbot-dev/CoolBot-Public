package dev.coolbot.bot.gui;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;

import javax.swing.*;
import javax.swing.RowSorter;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.Delayed;
import java.util.concurrent.RunnableScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Panel for monitoring threads, their memory usage, and current activity.
 */
public class ThreadMonitorPanel extends JPanel {
    private JTable threadTable;
    private DefaultTableModel tableModel;
    private JTable scheduledTasksTable;
    private DefaultTableModel scheduledTasksModel;
    private JTextArea stackTraceArea;
    private JScrollPane stackTraceScrollPane;
    private JButton refreshButton;
    private JCheckBox autoRefreshCheckBox;
    private JLabel lastUpdateLabel;
    private JSpinner refreshIntervalSpinner;
    private JLabel totalThreadsLabel;
    private JLabel cpuTimeLabel;
    
    private javax.swing.Timer refreshTimer;
    private ThreadMXBean threadMXBean;
    private boolean supportsCpuTime;
    
    private final String[] columnNames = {
        "Thread Name", 
        "State", 
        "CPU Time (ms)", 
        "Priority",
        "Daemon",
        "Current Method",
        "Next Scheduled Task"
    };
    
    private final String[] scheduledTaskColumnNames = {
        "Task Name",
        "Next Execution",
        "Time Until",
        "Periodic"
    };
    
    public ThreadMonitorPanel() {
        threadMXBean = ManagementFactory.getThreadMXBean();
        supportsCpuTime = threadMXBean.isThreadCpuTimeSupported();
        if (supportsCpuTime) {
            threadMXBean.setThreadCpuTimeEnabled(true);
        }
        
        initializeComponents();
        layoutComponents();

        // Only poll threads/tasks while the panel is actually visible; stop otherwise.
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) {
                return;
            }
            if (isShowing()) {
                refreshThreadData();
                refreshScheduledTasks();
                if (autoRefreshCheckBox.isSelected()) {
                    setupRefreshTimer((Integer) refreshIntervalSpinner.getValue());
                }
            } else if (refreshTimer != null) {
                refreshTimer.stop();
            }
        });
    }
    
    private void initializeComponents() {
        // Create thread table model
        tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
            
            @Override
            public Class<?> getColumnClass(int column) {
                if (column == 1) return Thread.State.class;
                if (column == 3) return Integer.class;  // Priority
                if (column == 4) return Boolean.class;  // Daemon
                return String.class;  // Thread Name, CPU Time, Current Method, Next Scheduled Task
            }
        };
        
        // Create thread table
        threadTable = new JTable(tableModel);
        threadTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        threadTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        threadTable.setRowSorter(new TableRowSorter<>(tableModel));
        threadTable.getTableHeader().setReorderingAllowed(false);
        
        // Set column widths
        threadTable.getColumnModel().getColumn(0).setPreferredWidth(200);
        threadTable.getColumnModel().getColumn(1).setPreferredWidth(100);
        threadTable.getColumnModel().getColumn(2).setPreferredWidth(120);
        threadTable.getColumnModel().getColumn(3).setPreferredWidth(70);
        threadTable.getColumnModel().getColumn(4).setPreferredWidth(70);
        threadTable.getColumnModel().getColumn(5).setPreferredWidth(300);
        threadTable.getColumnModel().getColumn(6).setPreferredWidth(180);
        
        // Create scheduled tasks table model
        scheduledTasksModel = new DefaultTableModel(scheduledTaskColumnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
            
            @Override
            public Class<?> getColumnClass(int column) {
                if (column == 3) return Boolean.class;  // Periodic
                return String.class;
            }
        };
        
        // Create scheduled tasks table
        scheduledTasksTable = new JTable(scheduledTasksModel);
        scheduledTasksTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        scheduledTasksTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        scheduledTasksTable.setRowSorter(new TableRowSorter<>(scheduledTasksModel));
        scheduledTasksTable.getTableHeader().setReorderingAllowed(false);
        
        // Set column widths for scheduled tasks table
        scheduledTasksTable.getColumnModel().getColumn(0).setPreferredWidth(250);
        scheduledTasksTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        scheduledTasksTable.getColumnModel().getColumn(2).setPreferredWidth(150);
        scheduledTasksTable.getColumnModel().getColumn(3).setPreferredWidth(80);
        
        // Add mouse listener to show stack trace
        threadTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 1) {
                    int row = threadTable.getSelectedRow();
                    if (row >= 0) {
                        int modelRow = threadTable.convertRowIndexToModel(row);
                        String threadName = (String) tableModel.getValueAt(modelRow, 0);
                        updateStackTrace(threadName);
                    }
                }
            }
        });
        
        // Stack trace area
        stackTraceArea = new JTextArea();
        stackTraceArea.setEditable(false);
        stackTraceArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        stackTraceArea.setBackground(Color.BLACK);
        stackTraceArea.setForeground(Color.GREEN);
        stackTraceScrollPane = new JScrollPane(stackTraceArea);
        stackTraceScrollPane.setPreferredSize(new Dimension(800, 200));
        
        // Control buttons
        refreshButton = new JButton("Refresh Now");
        refreshButton.addActionListener(e -> refreshThreadData());
        
        autoRefreshCheckBox = new JCheckBox("Auto-refresh", true);
        autoRefreshCheckBox.addActionListener(e -> {
            if (autoRefreshCheckBox.isSelected()) {
                int interval = (Integer) refreshIntervalSpinner.getValue();
                setupRefreshTimer(interval);
            } else {
                if (refreshTimer != null) {
                    refreshTimer.stop();
                }
            }
        });
        
        refreshIntervalSpinner = new JSpinner(new SpinnerNumberModel(5000, 50, 10000, 100));
        refreshIntervalSpinner.addChangeListener(e -> {
            if (autoRefreshCheckBox.isSelected()) {
                int interval = (Integer) refreshIntervalSpinner.getValue();
                setupRefreshTimer(interval);
            }
        });
        
        lastUpdateLabel = new JLabel("Last update: Never");
        totalThreadsLabel = new JLabel("Total Threads: 0");
        cpuTimeLabel = new JLabel("Total CPU Time: N/A");
    }
    
    private void layoutComponents() {
        setLayout(new BorderLayout());
        
        // Top panel with controls
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controlPanel.add(refreshButton);
        controlPanel.add(autoRefreshCheckBox);
        controlPanel.add(new JLabel("Interval (ms):"));
        controlPanel.add(refreshIntervalSpinner);
        controlPanel.add(new JSeparator(JSeparator.VERTICAL));
        controlPanel.add(totalThreadsLabel);
        controlPanel.add(new JSeparator(JSeparator.VERTICAL));
        controlPanel.add(cpuTimeLabel);
        controlPanel.add(new JSeparator(JSeparator.VERTICAL));
        controlPanel.add(lastUpdateLabel);
        
        // Thread table scroll pane
        JScrollPane threadTableScrollPane = new JScrollPane(threadTable);
        threadTableScrollPane.setPreferredSize(new Dimension(1200, 300));
        
        // Scheduled tasks table scroll pane
        JScrollPane scheduledTasksScrollPane = new JScrollPane(scheduledTasksTable);
        scheduledTasksScrollPane.setPreferredSize(new Dimension(1200, 200));
        
        // Create tabs for threads and scheduled tasks
        JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.addTab("Threads", threadTableScrollPane);
        tabbedPane.addTab("Scheduled Tasks", scheduledTasksScrollPane);
        
        // Split pane for tabs and stack trace
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabbedPane, stackTraceScrollPane);
        splitPane.setDividerLocation(400);
        splitPane.setResizeWeight(0.7);
        
        add(controlPanel, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        
    }
    
    private void setupRefreshTimer(int intervalMs) {
        if (refreshTimer != null) {
            refreshTimer.stop();
        }
        if (!isShowing()) {
            return;
        }
        refreshTimer = new javax.swing.Timer(intervalMs, e -> {
            refreshThreadData();
            refreshScheduledTasks();
        });
        refreshTimer.start();
    }
    
    private void refreshThreadData() {
        SwingUtilities.invokeLater(() -> {
            try {
                Map<Thread, StackTraceElement[]> threadMap = Thread.getAllStackTraces();
                long totalCpuTime = 0;
                DecimalFormat df = new DecimalFormat("#,##0.00");
                
                // Save and temporarily disable the sorter to avoid NullPointerException during updates
                RowSorter<? extends javax.swing.table.TableModel> rowSorter = threadTable.getRowSorter();
                List<? extends RowSorter.SortKey> sortKeys = null;
                
                if (rowSorter instanceof TableRowSorter) {
                    @SuppressWarnings("unchecked")
                    TableRowSorter<DefaultTableModel> sorter = (TableRowSorter<DefaultTableModel>) rowSorter;
                    sortKeys = new ArrayList<>(sorter.getSortKeys());
                    sorter.setSortKeys(null); // Disable sorting temporarily
                }
                
                // Clear existing rows
                tableModel.setRowCount(0);
                
                List<ThreadInfo> threadInfoList = new ArrayList<>();
                
                for (Thread thread : threadMap.keySet()) {
                    ThreadInfo info = new ThreadInfo();
                    info.thread = thread;
                    info.stackTrace = threadMap.get(thread);
                    
                    if (supportsCpuTime) {
                        @SuppressWarnings("deprecation")
                        long threadId = thread.getId();
                        long cpuTime = threadMXBean.getThreadCpuTime(threadId);
                        if (cpuTime > 0) {
                            info.cpuTime = cpuTime / 1_000_000; // Convert to milliseconds
                            totalCpuTime += cpuTime;
                        }
                    }
                    
                    
                    threadInfoList.add(info);
                }
                
                // Sort by CPU time (descending)
                threadInfoList.sort((a, b) -> Long.compare(b.cpuTime, a.cpuTime));
                
                // Get scheduled task information for scheduler threads
                Map<String, ScheduledTaskInfo> scheduledTaskMap = getScheduledTaskInfoMap();
                
                // Add rows to table
                for (ThreadInfo info : threadInfoList) {
                    String currentMethod = "N/A";
                    if (info.stackTrace.length > 0) {
                        StackTraceElement top = info.stackTrace[0];
                        currentMethod = top.getClassName() + "." + top.getMethodName() + "()";
                    }
                    
                    // Try to find scheduled task info for this thread
                    String nextTaskInfo = "N/A";
                    String threadName = info.thread.getName();
                    if (threadName.startsWith("CB Task Thread-")) {
                        // This is a scheduler thread, check if it has scheduled tasks
                        nextTaskInfo = getNextScheduledTaskForThread(threadName, scheduledTaskMap);
                    }
                    
                    Object[] row = {
                        threadName,
                        info.thread.getState(),
                        info.cpuTime > 0 ? df.format(info.cpuTime) : "N/A",
                        info.thread.getPriority(),
                        info.thread.isDaemon(),
                        currentMethod,
                        nextTaskInfo
                    };
                    tableModel.addRow(row);
                }
                
                // Re-enable the sorter and restore sort keys
                if (rowSorter instanceof TableRowSorter && sortKeys != null && !sortKeys.isEmpty()) {
                    try {
                        @SuppressWarnings("unchecked")
                        TableRowSorter<DefaultTableModel> sorter = (TableRowSorter<DefaultTableModel>) rowSorter;
                        sorter.setSortKeys(sortKeys);
                    } catch (Exception e) {
                        // If restoring sort fails, just continue without sorting
                    }
                }
                
                // Update statistics
                totalThreadsLabel.setText("Total Threads: " + threadInfoList.size());
                
                if (supportsCpuTime && totalCpuTime > 0) {
                    double totalSeconds = totalCpuTime / 1_000_000_000.0;
                    cpuTimeLabel.setText("Total CPU Time: " + df.format(totalSeconds) + " s");
                } else {
                    cpuTimeLabel.setText("Total CPU Time: N/A (not supported)");
                }
                
                lastUpdateLabel.setText("Last update: " + new Date().toString());
                
            } catch (Exception e) {
                Log.logStackTrace(e);
                stackTraceArea.setText("Error refreshing thread data: " + e.getMessage() + "\n");
                stackTraceArea.append(getStackTraceString(e));
            }
        });
    }
    
    private void updateStackTrace(String threadName) {
        try {
            Map<Thread, StackTraceElement[]> threadMap = Thread.getAllStackTraces();
            
            for (Thread thread : threadMap.keySet()) {
                if (thread.getName().equals(threadName)) {
                    StackTraceElement[] stackTrace = threadMap.get(thread);
                    StringBuilder sb = new StringBuilder();
                    
                    sb.append("Thread: ").append(thread.getName()).append("\n");
                    @SuppressWarnings("deprecation")
                    long threadId = thread.getId();
                    sb.append("ID: ").append(threadId).append("\n");
                    sb.append("State: ").append(thread.getState()).append("\n");
                    sb.append("Priority: ").append(thread.getPriority()).append("\n");
                    sb.append("Daemon: ").append(thread.isDaemon()).append("\n");
                    sb.append("Alive: ").append(thread.isAlive()).append("\n");
                    
                    if (supportsCpuTime) {
                        long cpuTime = threadMXBean.getThreadCpuTime(threadId);
                        if (cpuTime > 0) {
                            sb.append("CPU Time: ").append(cpuTime / 1_000_000).append(" ms\n");
                        }
                    }
                    
                    
                    sb.append("\n--- Stack Trace ---\n");
                    for (StackTraceElement element : stackTrace) {
                        sb.append("  at ").append(element.toString()).append("\n");
                    }
                    
                    stackTraceArea.setText(sb.toString());
                    stackTraceScrollPane.getVerticalScrollBar().setValue(0);
                    return;
                }
            }
            
            stackTraceArea.setText("Thread not found: " + threadName);
            
        } catch (Exception e) {
            stackTraceArea.setText("Error getting stack trace: " + e.getMessage() + "\n");
            stackTraceArea.append(getStackTraceString(e));
        }
    }
    
    private String getStackTraceString(Throwable e) {
        StringBuilder sb = new StringBuilder();
        for (StackTraceElement element : e.getStackTrace()) {
            sb.append("  at ").append(element.toString()).append("\n");
        }
        return sb.toString();
    }
    
    private void refreshScheduledTasks() {
        SwingUtilities.invokeLater(() -> {
            try {
                // Clear existing rows
                scheduledTasksModel.setRowCount(0);
                
                // Get scheduled tasks from Bot.scheduler
                List<ScheduledTaskInfo> tasks = getScheduledTasks();
                
                SimpleDateFormat dateFormat = new SimpleDateFormat("HH:mm:ss.SSS");
                long currentTimeMillis = System.currentTimeMillis();
                
                // Add rows to scheduled tasks table
                for (ScheduledTaskInfo task : tasks) {
                    // Get the delay directly from the task (it's a Delayed)
                    long delayNanos = task.delayNanos;
                    String nextExecution = "N/A";
                    String timeUntil = "N/A";
                    
                    if (delayNanos > 0) {
                        // Convert to milliseconds for display
                        long delayMs = TimeUnit.NANOSECONDS.toMillis(delayNanos);
                        long delaySeconds = delayMs / 1000;
                        long delayMinutes = delaySeconds / 60;
                        long delayHours = delayMinutes / 60;
                        
                        if (delayHours > 0) {
                            timeUntil = String.format("%dh %dm %ds", delayHours, delayMinutes % 60, delaySeconds % 60);
                        } else if (delayMinutes > 0) {
                            timeUntil = String.format("%dm %ds", delayMinutes, delaySeconds % 60);
                        } else {
                            timeUntil = String.format("%.2fs", delayMs / 1000.0);
                        }
                        
                        // Calculate absolute time
                        long nextExecutionMs = currentTimeMillis + delayMs;
                        nextExecution = dateFormat.format(new Date(nextExecutionMs));
                    } else if (delayNanos < 0) {
                        timeUntil = "Overdue";
                        nextExecution = "Past";
                    }
                    
                    Object[] row = {
                        task.taskName,
                        nextExecution,
                        timeUntil,
                        task.isPeriodic
                    };
                    scheduledTasksModel.addRow(row);
                }
                
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        });
    }
    
    private List<ScheduledTaskInfo> getScheduledTasks() {
        List<ScheduledTaskInfo> tasks = new ArrayList<>();
        
        try {
            if (Bot.scheduler == null || !(Bot.scheduler instanceof ScheduledThreadPoolExecutor)) {
                return tasks;
            }
            
            ScheduledThreadPoolExecutor executor = (ScheduledThreadPoolExecutor) Bot.scheduler;
            java.util.concurrent.BlockingQueue<Runnable> queue = executor.getQueue();
            
            for (Runnable runnable : queue) {
                ScheduledTaskInfo info = extractScheduledTaskInfo(runnable);
                if (info != null) {
                    tasks.add(info);
                }
            }
            
            // Sort by delay (earliest first)
            tasks.sort(Comparator.comparingLong(a -> a.delayNanos));
            
        } catch (Exception e) {
            // Reflection may fail, return empty list
        }
        
        return tasks;
    }
    
    private ScheduledTaskInfo extractScheduledTaskInfo(Runnable runnable) {
        try {
            // ScheduledThreadPoolExecutor uses ScheduledFutureTask internally
            // which implements both Runnable and Delayed
            if (!(runnable instanceof Delayed) || !(runnable instanceof RunnableScheduledFuture)) {
                return null;
            }
            
            Delayed delayed = (Delayed) runnable;
            RunnableScheduledFuture<?> task = (RunnableScheduledFuture<?>) runnable;
            
            // Use getDelay to get the delay until next execution (in nanoseconds)
            long delayNanos = delayed.getDelay(TimeUnit.NANOSECONDS);
            
            boolean isPeriodic = task.isPeriodic();
            
            // Get task name from the runnable
            String taskName = extractTaskName(task);
            
            ScheduledTaskInfo info = new ScheduledTaskInfo();
            info.taskName = taskName;
            info.delayNanos = delayNanos;
            info.isPeriodic = isPeriodic;
            
            return info;
            
        } catch (Exception e) {
            // Extraction failed, return null
            return null;
        }
    }
    
    private String extractTaskName(RunnableScheduledFuture<?> task) {
        // FutureTask.toString() ends with "[Not completed, task = <runnable>]". Parse that instead of
        // reflecting into JDK internals, which is blocked on JDK 9+ and throws on every refresh.
        String text = String.valueOf(task);
        int taskIdx = text.indexOf("task = ");
        if (taskIdx >= 0) {
            text = text.substring(taskIdx + "task = ".length());
        }
        int lambdaIdx = text.indexOf("$$Lambda");
        if (lambdaIdx > 0) {
            text = text.substring(0, lambdaIdx);
        } else {
            int atIdx = text.indexOf('@');
            if (atIdx > 0) {
                text = text.substring(0, atIdx);
            }
        }
        int lastDot = text.lastIndexOf('.');
        String name = (lastDot >= 0 ? text.substring(lastDot + 1) : text).replace("]", "").trim();
        return name.isEmpty() ? task.getClass().getSimpleName() : name;
    }
    
    private Map<String, ScheduledTaskInfo> getScheduledTaskInfoMap() {
        Map<String, ScheduledTaskInfo> map = new HashMap<>();
        List<ScheduledTaskInfo> tasks = getScheduledTasks();
        for (ScheduledTaskInfo task : tasks) {
            map.put(task.taskName, task);
        }
        return map;
    }
    
    private String getNextScheduledTaskForThread(String threadName, Map<String, ScheduledTaskInfo> taskMap) {
        // Find the earliest scheduled task (they're sorted by delay)
        if (taskMap.isEmpty()) {
            return "No tasks";
        }
        
        ScheduledTaskInfo earliest = taskMap.values().stream()
            .min(Comparator.comparingLong(a -> a.delayNanos))
            .orElse(null);
        
        if (earliest == null) {
            return "No tasks";
        }
        
        long delayNanos = earliest.delayNanos;
        if (delayNanos <= 0) {
            return "Running now";
        }
        
        long delayMs = TimeUnit.NANOSECONDS.toMillis(delayNanos);
        if (delayMs < 1000) {
            return String.format("%dms", delayMs);
        } else if (delayMs < 60000) {
            return String.format("%.1fs", delayMs / 1000.0);
        } else {
            long minutes = delayMs / 60000;
            return String.format("%dm", minutes);
        }
    }
    
    private static class ThreadInfo {
        Thread thread;
        StackTraceElement[] stackTrace;
        long cpuTime = 0;
    }
    
    private static class ScheduledTaskInfo {
        String taskName;
        long delayNanos;  // Delay until next execution in nanoseconds (from getDelay())
        boolean isPeriodic;
    }
}

