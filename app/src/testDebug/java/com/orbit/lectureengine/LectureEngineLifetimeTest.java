package com.orbit.lectureengine;

import org.junit.Test;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class LectureEngineLifetimeTest {
    @Test public void retiringAnActiveBindingCannotFreeOrCancelItsSuccessor() {
        ArrayDeque<Runnable> queue = new ArrayDeque<>();
        List<String> events = new ArrayList<>();
        LectureEngineLifetime lifetime = new LectureEngineLifetime(queue::add,
            () -> events.add("reset"), () -> events.add("cancel"), () -> events.add("unload"));
        LectureEngineLifetime.Lease first = lifetime.open();
        assertTrue(lifetime.submit(first, "first-peer", true, began -> {
            assertTrue(began);
            events.add("first");
            LectureEngineLifetime.Lease second = lifetime.open();
            assertTrue(lifetime.submit(second, "second-peer", true, newBegan -> {
                assertTrue(newBegan);
                events.add("second");
                lifetime.cancel(first, "first-peer");
                lifetime.cancel(second, "other-peer");
                assertTrue(lifetime.current(second));
                return () -> events.add("second-reply");
            }));
            assertFalse(lifetime.submit(first, "first-peer", true, ignored -> null));
            return () -> events.add("stale-reply");
        }));
        while (!queue.isEmpty()) queue.removeFirst().run();
        assertEquals(List.of("reset", "first", "cancel", "unload", "reset", "second", "second-reply"), events);
    }

    @Test public void queuedRetiredOperationNeverResetsTheNextBindingAndOnlyItsPeerCanCancel() {
        ArrayDeque<Runnable> queue = new ArrayDeque<>();
        List<String> events = new ArrayList<>();
        LectureEngineLifetime lifetime = new LectureEngineLifetime(queue::add,
            () -> events.add("reset"), () -> events.add("cancel"), () -> events.add("unload"));
        LectureEngineLifetime.Lease first = lifetime.open();
        assertFalse(lifetime.submit(first, "peer", false, ignored -> null));
        assertTrue(lifetime.submit(first, "peer", true, began -> {
            assertFalse(began); events.add("close-descriptor");
            return () -> events.add("stale");
        }));
        lifetime.cancel(first, "other");
        assertTrue(lifetime.current(first));
        LectureEngineLifetime.Lease second = lifetime.open();
        assertTrue(lifetime.submit(second, "next", true, began -> {
            assertTrue(began); events.add("success"); return () -> events.add("reply");
        }));
        while (!queue.isEmpty()) queue.removeFirst().run();
        assertEquals(List.of("close-descriptor", "unload", "reset", "success", "reply"), events);
        assertTrue(lifetime.submit(second, "next", false, began -> null));
    }
}
