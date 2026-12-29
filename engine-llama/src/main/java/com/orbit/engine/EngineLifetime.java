package com.orbit.engine;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One queue for the lifetime of the process, not the lifetime of a Service object. */
final class EngineLifetime {
    enum Submission { ACCEPTED, BUSY, RETIRED }

    static final class Lease {
        private Lease() {}
        private Ticket active;
    }
    static final class Ticket {
        private final Lease lease;
        private final int id;
        private final Object peer;
        private boolean started, cancelled;
        private Ticket(Lease lease, int id, Object peer) {
            this.lease=lease; this.id=id; this.peer=peer;
        }
    }

    private final Executor serial;
    private final Runnable nativeCancel, nativeUnload;
    private Lease current;

    /** serial must execute in submission order and must never run two commands at once.
     * nativeCancel must be safe to call during the native operation; other hooks run on serial only. */
    EngineLifetime(Executor serial, Runnable nativeCancel, Runnable nativeUnload) {
        this.serial=serial; this.nativeCancel=nativeCancel; this.nativeUnload=nativeUnload;
    }

    synchronized Lease open() {
        if(current!=null) retire(current);
        current=new Lease();
        return current;
    }

    synchronized void retire(Lease lease) {
        if(lease==null || lease!=current) return;
        if(lease.active!=null) cancel(lease.active);
        current=null;
        // Enqueue under the same lock as submit, so this cleanup always precedes a new lease's work.
        serial.execute(nativeUnload);
    }

    synchronized Submission submit(Lease lease, int id, Object peer, Consumer<Ticket> operation) {
        if(lease==null || lease!=current) return Submission.RETIRED;
        if(lease.active!=null) return Submission.BUSY;
        Ticket ticket=new Ticket(lease,id,peer);
        lease.active=ticket;
        serial.execute(()->operation.accept(ticket));
        return Submission.ACCEPTED;
    }

    synchronized void cancel(Lease lease, int id, Object peer) {
        if(lease==null || lease!=current) return;
        Ticket ticket=lease.active;
        if(ticket!=null && ticket.id==id && ticket.peer.equals(peer)) cancel(ticket);
    }
    private void cancel(Ticket ticket) {
        if(ticket.cancelled) return;
        ticket.cancelled=true;
        if(ticket.started) nativeCancel.run();
    }

    synchronized boolean begin(Ticket ticket, Runnable reset) {
        if(ticket.lease!=current || ticket.lease.active!=ticket || ticket.cancelled) return false;
        reset.run();
        ticket.started=true;
        return true;
    }

    synchronized boolean canReply(Ticket ticket) {
        return ticket.lease==current && ticket.lease.active==ticket && !ticket.cancelled;
    }

    /** Only release this exact ticket. Never clear or cancel a subsequent lease's request. */
    synchronized boolean finish(Ticket ticket) {
        if(ticket.lease.active==ticket) {
            ticket.started=false;
            ticket.lease.active=null;
        }
        return ticket.cancelled;
    }
}
