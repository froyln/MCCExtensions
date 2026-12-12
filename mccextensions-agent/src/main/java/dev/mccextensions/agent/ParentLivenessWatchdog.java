package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ServerBridge;
import dev.mccextensions.runtime.MCCExtensionsRuntime;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Connects to the launcher's local 127.0.0.1 control socket.
 * If the launcher sends SHUTDOWN or terminates unexpectedly (even via SIGKILL), the socket closes
 * immediately and this watchdog triggers graceful server shutdown so no orphaned server JVM remains.
 */
public final class ParentLivenessWatchdog {
    private final int port;
    private final String token;

    public ParentLivenessWatchdog(int port, String token) {
        this.port = port;
        this.token = token;
    }

    public void start() {
        if (port <= 0) {
            return;
        }
        Thread t = new Thread(this::runLoop, "MCCExtensions-ParentWatchdog");
        t.setDaemon(true);
        t.start();
    }

    private void runLoop() {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port);
             BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {

            out.write("HELLO " + token + "\n");
            out.flush();

            String line;
            while ((line = in.readLine()) != null) {
                if ("SHUTDOWN".equalsIgnoreCase(line.trim())) {
                    triggerGracefulStop("Launcher requested shutdown", false);
                }
            }
            // EOF means parent launcher died (including SIGKILL)
            triggerGracefulStop("Parent launcher connection lost (EOF)", true);
        } catch (Throwable e) {
            triggerGracefulStop("Parent launcher connection closed: " + e.getMessage(), true);
        }
    }

    private static void triggerGracefulStop(String reason, boolean disconnected) {
        System.err.println("[MCCExtensions] " + reason + "; initiating server shutdown");
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) {
            ServerBridge bridge = rt.bridge();
            if (bridge != null) {
                try {
                    bridge.initiateServerShutdown();
                } catch (Throwable ignored) {
                }
            }
            rt.onServerStopping(reason);
        }
        if (!disconnected) return;
        // Fallback hard-exit timer if the server thread was blocked during early boot or hung
        Thread fallback = new Thread(() -> {
            try {
                Thread.sleep(15000L);
            } catch (InterruptedException ignored) {
            }
            System.err.println("[MCCExtensions] Graceful shutdown timed out after parent disconnect; halting JVM");
            Runtime.getRuntime().halt(1);
        }, "MCCExtensions-ShutdownFallback");
        fallback.setDaemon(true);
        fallback.start();
    }
}
