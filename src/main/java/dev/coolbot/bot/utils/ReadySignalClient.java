package dev.coolbot.bot.utils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * TCP client for checking new process readiness during updates.
 * Connects to localhost:45678 to check if new process is ready.
 */
public class ReadySignalClient {
    private static final int READY_SIGNAL_PORT = 45678;
    /** Prefer IPv4 loopback - on some Windows setups {@code localhost} resolves to IPv6 first and misses an IPv4-only listener. */
    private static final InetAddress LOOPBACK_IPV4;
    static {
        InetAddress a;
        try {
            a = InetAddress.getByName("127.0.0.1");
        } catch (Exception e) {
            a = InetAddress.getLoopbackAddress();
        }
        LOOPBACK_IPV4 = a;
    }
    private static final int CONNECTION_TIMEOUT_MS = 1000;
    private static final int READ_TIMEOUT_MS = 2000;
    
    /**
     * Checks if the new process is ready.
     * @param timeoutSeconds Maximum time to wait for ready signal
     * @return true if new process is ready, false otherwise
     */
    public static boolean waitForReady(int timeoutSeconds) {
        long startTime = System.currentTimeMillis();
        long timeoutMs = timeoutSeconds * 1000L;
        int attemptCount = 0;
        
        Log.info("Starting to wait for new process ready signal (timeout: " + timeoutSeconds + "s, checking every 500ms)");
        
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            attemptCount++;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(LOOPBACK_IPV4, READY_SIGNAL_PORT), CONNECTION_TIMEOUT_MS);
                socket.setSoTimeout(READ_TIMEOUT_MS);
                
                try (PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
                     BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {
                    
                    out.println("CHECK_READY");
                    String response = in.readLine();
                    
                    if ("READY".equals(response)) {
                        long elapsed = System.currentTimeMillis() - startTime;
                        Log.info("New process is ready! (took " + elapsed + "ms, " + attemptCount + " attempts)");
                        return true;
                    } else if ("NOT_READY".equals(response)) {
                        if (attemptCount % 10 == 0) { // Log every 5 seconds (10 attempts * 500ms)
                            long elapsed = System.currentTimeMillis() - startTime;
                            Log.info("New process not ready yet (attempt " + attemptCount + ", elapsed: " + elapsed + "ms)");
                        }
                    } else {
                        Log.warn("Unexpected response from new process: " + response);
                    }
                }
            } catch (java.net.ConnectException e) {
                // Connection refused - new process might not be started yet or server not ready
                // This could also mean the new process crashed before starting ReadySignalServer
                if (attemptCount % 10 == 0) { // Log every 5 seconds
                    long elapsed = System.currentTimeMillis() - startTime;
                    Log.warn("Could not connect to new process (attempt " + attemptCount + ", elapsed: " + elapsed + "ms): " + e.getMessage());
                    Log.warn("This may indicate: 1) New process not started yet, 2) ReadySignalServer not started, or 3) New process crashed");
                }
            } catch (IOException e) {
                // Other connection errors
                if (attemptCount % 10 == 0) { // Log every 5 seconds
                    long elapsed = System.currentTimeMillis() - startTime;
                    Log.warn("Connection error (attempt " + attemptCount + ", elapsed: " + elapsed + "ms): " + e.getMessage());
                }
            }
            
            // Wait before retrying
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Log.error("Wait interrupted");
                return false;
            }
        }
        
        long elapsed = System.currentTimeMillis() - startTime;
        Log.error("Timeout waiting for new process to become ready after " + elapsed + "ms (" + attemptCount + " attempts)");
        return false;
    }
    
    /**
     * Sends shutdown complete signal to new process.
     */
    public static void sendShutdownComplete() {
        IOException last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(LOOPBACK_IPV4, READY_SIGNAL_PORT), CONNECTION_TIMEOUT_MS);
                socket.setSoTimeout(READ_TIMEOUT_MS);

                try (PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
                     BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {

                    out.println("SHUTDOWN_COMPLETE");
                    String response = in.readLine();

                    if ("ACK".equals(response)) {
                        Log.info("Shutdown complete signal acknowledged by new process");
                        return;
                    }
                    Log.warn("Unexpected response from new process: " + response);
                }
            } catch (IOException e) {
                last = e;
                Log.warn("Shutdown complete signal attempt " + attempt + "/5 failed: " + e.getMessage());
                try {
                    Thread.sleep(400L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    Log.error("Interrupted while retrying shutdown complete signal");
                    return;
                }
            }
        }
        if (last != null) {
            Log.warn("Could not send shutdown complete signal after retries: " + last.getMessage());
        }
    }
}

