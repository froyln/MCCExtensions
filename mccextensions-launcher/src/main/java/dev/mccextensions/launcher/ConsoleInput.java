package dev.mccextensions.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class ConsoleInput implements AutoCloseable {
    private final InputStream input;
    private final boolean stopOnEof;
    private final Thread reader = new Thread(this::pump, "MCCExtensions-StdinPump");
    private OutputStream target;
    private Runnable stop;
    private boolean closed;
    private boolean eof;

    ConsoleInput(InputStream input, boolean stopOnEof) {
        this.input = input;
        this.stopOnEof = stopOnEof;
        reader.setDaemon(true);
    }

    synchronized void attach(OutputStream stream, Runnable onEof) {
        target = stream;
        stop = onEof;
        if (reader.getState() == Thread.State.NEW) reader.start();
        if (eof && stopOnEof) onEof.run();
        notifyAll();
    }

    synchronized void detach() {
        target = null;
        stop = null;
    }

    private void pump() {
        byte[] buffer = new byte[1024];
        try {
            while (true) {
                int count = input.read(buffer);
                OutputStream stream;
                Runnable onEof;
                synchronized (this) {
                    while (!closed && target == null) wait();
                    if (closed) return;
                    stream = target;
                    onEof = stop;
                    if (count < 0) eof = true;
                }
                if (count < 0) {
                    if (stopOnEof) onEof.run();
                    return;
                }
                try {
                    stream.write(buffer, 0, count);
                    stream.flush();
                } catch (IOException childExited) {
                    synchronized (this) {
                        if (target == stream) detach();
                    }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {}
    }

    @Override public synchronized void close() {
        closed = true;
        detach();
        notifyAll();
        reader.interrupt();
    }
}
