package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Particles;
import java.util.HashSet;
import java.util.Set;

/** Only the owning plugin retains an engine. No idle tickers. */
final class ParticleEngine implements Particles.Engine {
    final int liveLimit, drawLimit, eventLimit;
    private boolean closed;
    private final Set<Session> sessions = new HashSet<>();

    ParticleEngine(int live, int draws, int events) {
        liveLimit = live;
        drawLimit = draws;
        eventLimit = events;
    }

    synchronized void add(Session session) {
        if (closed) throw new IllegalStateException("Engine closed");
        sessions.add(session);
    }

    synchronized void remove(Session session) {
        sessions.remove(session);
    }

    synchronized int active() {
        return sessions.size();
    }

    @Override
    public void close() {
        Set<Session> copy;
        synchronized (this) {
            closed = true;
            copy = Set.copyOf(sessions);
            sessions.clear();
        }
        copy.forEach(Session::stop);
    }
}
