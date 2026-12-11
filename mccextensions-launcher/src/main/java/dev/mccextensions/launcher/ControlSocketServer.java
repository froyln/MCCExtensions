package dev.mccextensions.launcher;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Localhost loopback server watched by the child agent's ParentLivenessWatchdog.
 * If the launcher sends SHUTDOWN or is killed with SIGKILL, the socket closes immediately
 * and the child server initiates graceful shutdown.
 */
public final class ControlSocketServer implements Closeable {
    private final ServerSocket serverSocket;
    private final String token;
    private volatile Socket clientSocket;
    private volatile BufferedWriter clientWriter;
    private volatile boolean closed = false;

    public ControlSocketServer() throws IOException {
        this.serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        this.token = randomHex(16);
    }

    public int port() { return serverSocket.getLocalPort(); }
    public String token() { return token; }

    public void startAccepting() {
        Thread t = new Thread(() -> {
            try {
                while (!closed) {
                    Socket s = serverSocket.accept();
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    String hello = in.readLine();
                    if (("HELLO " + token).equals(hello)) {
                        this.clientSocket = s;
                        this.clientWriter = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
                        return;
                    } else {
                        s.close();
                    }
                }
            } catch (IOException ignored) {
            }
        }, "MCCExtensions-ControlSocket");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void sendShutdown() {
        BufferedWriter w = clientWriter;
        if (w != null) {
            try {
                w.write("SHUTDOWN\n");
                w.flush();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (clientSocket != null) {
            try { clientSocket.close(); } catch (IOException ignored) {}
        }
        try { serverSocket.close(); } catch (IOException ignored) {}
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
