package app.cotejo.core;

import app.cotejo.vfs.Vfs;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A file operation that can run in the background, be paused and be cancelled. */
public final class Task implements Runnable, Vfs.Progress {
    public interface Body { void run(Task t) throws IOException; }
    public enum State { WAITING, RUNNING, PAUSED, DONE, FAILED, CANCELLED }

    public final String title;
    private final Body body;
    public final List<String> log = Collections.synchronizedList(new ArrayList<>());
    public volatile State state = State.WAITING;
    public volatile String current = "";
    public volatile long bytes;
    public volatile int items, errors;
    private boolean paused, cancelled;
    public Runnable finished = () -> {};

    public Task(String title, Body body) { this.title = title; this.body = body; }

    @Override public void run() {
        state = State.RUNNING;
        try {
            body.run(this);
            state = errors > 0 ? State.FAILED : State.DONE;
        } catch (InterruptedIOException e) {
            state = State.CANCELLED;
        } catch (IOException | RuntimeException e) {
            error(title, e);
            state = State.FAILED;
        } finally {
            finished.run();
        }
    }

    public synchronized void pause(boolean p) { paused = p; if (state == State.RUNNING || state == State.PAUSED) state = p ? State.PAUSED : State.RUNNING; notifyAll(); }
    public synchronized void cancel() { cancelled = true; paused = false; notifyAll(); }
    public boolean over() { return state == State.DONE || state == State.FAILED || state == State.CANCELLED; }

    /** Call between steps: waits while paused and stops when cancelled. */
    public synchronized void check() throws InterruptedIOException {
        while (paused && !cancelled) try { wait(); } catch (InterruptedException e) { cancelled = true; }
        if (cancelled) throw new InterruptedIOException("Cancelado");
    }

    @Override public void bytes(long n) throws IOException { bytes += n; check(); }

    public void step(String what) throws IOException { check(); current = what; }
    public void ok(String what) { items++; log.add(what); }
    public void error(String what, Exception e) { errors++; log.add("ERROR " + what + ": " + FolderCompare.message(e)); }
}
