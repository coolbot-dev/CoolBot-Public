package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TCP server for inter-process communication during updates.
 * Listens on localhost:45678 and responds to readiness checks.
 */
public class ReadySignalServer {
    private static final int READY_SIGNAL_PORT = 45678;
    private static ServerSocket serverSocket;
    private static Thread serverThread;
    private static final AtomicBoolean shutdownComplete = new AtomicBoolean(false);
    private static final AtomicBoolean waitingForShutdown = new AtomicBoolean(false);
    private static final AtomicBoolean hasReceivedConnection = new AtomicBoolean(false);
    
    /**
     * Starts the ready signal server socket.
     * Should be called when JDA reaches CONNECTED status.
     */
    public static void start() {
        Log.info("ReadySignalServer.start() called");
        if (serverSocket != null) {
            Log.warn("Ready signal server already started (serverSocket != null)");
            return;
        }
        
        try {
            Log.info("Attempting to create ServerSocket on port " + READY_SIGNAL_PORT);
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true); // Allow port reuse if previous instance crashed
            // Loopback only: the old/new process handoff never needs this port reachable from the network
            serverSocket.bind(new java.net.InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), READY_SIGNAL_PORT));
            Log.info("ServerSocket created successfully on port " + READY_SIGNAL_PORT);
            
            serverThread = new Thread(() -> {
                Thread.currentThread().setName("ReadySignalServer");
                while (!shutdownComplete.get()) {
                    ServerSocket currentSocket = serverSocket; // Capture reference to avoid race condition
                    if (currentSocket == null || currentSocket.isClosed()) {
                        break;
                    }
                    try {
                        Socket clientSocket = currentSocket.accept();
                        hasReceivedConnection.set(true);
                        handleClient(clientSocket);
                    } catch (IOException e) {
                        // Check if socket is still valid before logging error
                        if (currentSocket != null && !currentSocket.isClosed()) {
                            Log.error("Error accepting client connection: " + e.getMessage());
                        }
                        // If socket was closed, break out of loop
                        if (currentSocket == null || currentSocket.isClosed()) {
                            break;
                        }
                    }
                }
            });
            serverThread.setDaemon(true);
            Log.info("Starting ReadySignalServer thread...");
            serverThread.start();
            Log.info("Ready signal server started successfully on port " + READY_SIGNAL_PORT + " - waiting for connections");
        } catch (IOException e) {
            // Port might be in use from previous instance, log and continue
            Log.error("Failed to start ready signal server on port " + READY_SIGNAL_PORT + " (port may be in use): " + e.getMessage());
            Log.logStackTrace(e);
        }
    }
    
    /**
     * Handles a client connection.
     */
    private static void handleClient(Socket clientSocket) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream()));
             PrintWriter out = new PrintWriter(clientSocket.getOutputStream(), true)) {
            
            String request = in.readLine();
            if (request == null) {
                return;
            }
            
            if ("CHECK_READY".equals(request)) {
                // Check if JDA is ready AND ReadyEvent initialization is complete
                // Mark that we're in an update scenario (old process is waiting)
                waitingForShutdown.set(true);
                
                // Only respond READY if:
                // 1. ReadyEvent initialization is complete (all managers/listeners initialized)
                // 2. JDA exists and is CONNECTED
                // Note: We check readyEventInitializationComplete, not isReady, because during updates
                // the new process should report READY even if isReady=false (until old process hands off)
                boolean isReady = Bot.readyEventInitializationComplete && Bot.jda != null && 
                    Bot.jda.getStatus() == net.dv8tion.jda.api.JDA.Status.CONNECTED;
                String response = isReady ? "READY" : "NOT_READY";
                out.println(response);
                Log.info("Ready check received - responding: " + response + " (isReady=" + Bot.isReady + ", initComplete=" + Bot.readyEventInitializationComplete + ", jda=" + (Bot.jda != null) + ", status=" + (Bot.jda != null ? Bot.jda.getStatus() : "null") + ")");
            } else if ("SHUTDOWN_COMPLETE".equals(request)) {
                out.println("ACK");
                Log.info("Received SHUTDOWN_COMPLETE signal from old process");
                UpdateHandoffCoordinator.tryApplyOldProcessReleased("tcp_shutdown_complete", serverSocket);
            } else {
                out.println("UNKNOWN");
            }
        } catch (IOException e) {
            Log.error("Error handling client connection: " + e.getMessage());
        } finally {
            try {
                clientSocket.close();
            } catch (IOException e) {
                // Ignore
            }
        }
    }
    
    /**
     * Stops the ready signal server.
     * Resets state so the server can be restarted if needed.
     */
    public static void stop() {
        shutdownComplete.set(true);
        waitingForShutdown.set(false);
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                Log.error("Error closing ready signal server: " + e.getMessage());
            }
        }
        // Reset socket and thread references so start() can be called again
        serverSocket = null;
        serverThread = null;
        // Reset shutdownComplete so a new server can start
        shutdownComplete.set(false);
        hasReceivedConnection.set(false);
    }
    
    /**
     * Checks if we're waiting for shutdown complete (i.e., in an update scenario).
     */
    public static boolean isWaitingForShutdown() {
        return waitingForShutdown.get();
    }
    
    /**
     * Checks if the ready signal server has received any connection attempts.
     * Used to detect if we're in an update scenario (old process will connect).
     */
    public static boolean hasReceivedConnection() {
        return hasReceivedConnection.get();
    }

    /** Used by {@link UpdateHandoffCoordinator}; not general-purpose. */
    static void applyHandoffStateFlags() {
        shutdownComplete.set(true);
        waitingForShutdown.set(false);
    }

    static ServerSocket getActiveServerSocket() {
        return serverSocket;
    }
}

