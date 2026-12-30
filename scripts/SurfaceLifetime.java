import com.sun.jdi.*;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.event.*;
import com.sun.jdi.request.*;
import java.util.*;

/** Host-only debugger for a disposable device. Records symbols, never object contents or arguments. */
class SurfaceLifetime {
    private final Map<Long, String> origins = new HashMap<>();
    private final Set<ReferenceType> installed = new HashSet<>();
    private int captured = 0, matched = 0;

    public static void main(String[] args) throws Exception {
        var connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(c -> c.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
        var options = connector.defaultArguments();
        options.get("hostname").setValue("127.0.0.1");
        options.get("port").setValue(args[0]);
        options.get("timeout").setValue("5000");
        var vm = connector.attach(options);
        new SurfaceLifetime().watch(vm, args.length == 1 ? "android.view.SurfaceControl" : args[1]);
    }

    private void watch(VirtualMachine vm, String typeName) throws Exception {
        try {
            vm.suspend();
            try {
                var prepare = vm.eventRequestManager().createClassPrepareRequest();
                prepare.addClassFilter(typeName);
                prepare.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
                prepare.enable();
                for (var t : vm.classesByName(typeName)) if (t.isPrepared()) install(vm,t);
            } finally { vm.resume(); }
            for (;;) {
                var events = vm.eventQueue().remove();
                try {
                    for (var event : events) {
                        if (event instanceof ClassPrepareEvent p) install(vm,p.referenceType());
                        if (event instanceof BreakpointEvent b) observe(b);
                        if (event instanceof VMDisconnectEvent) return;
                    }
                } finally { events.resume(); }
            }
        } catch (VMDisconnectedException ended) {
            // Instrumentation terminates the test process when it returns.
        } finally {
            System.out.println("surface trace: tracked=" + captured + " matched=" + matched);
            try { vm.dispose(); } catch (VMDisconnectedException ended) { }
        }
    }

    private void install(VirtualMachine vm, ReferenceType type) {
        if (!installed.add(type)) return;
        for (String name : List.of("setUnreleasedWarningCallSite","release","finalize")) {
            var method = type.methodsByName(name).get(0);
            var request = vm.eventRequestManager().createBreakpointRequest(method.location());
            request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
            request.enable();
        }
        System.out.println("surface trace: ready");
    }

    private void observe(BreakpointEvent event) throws Exception {
        var thread = event.thread();
        var self = thread.frame(0).thisObject();
        long id = self.uniqueID(); // Never disable collection: the finalizer must still run.
        String method = event.location().method().name();
        if (method.equals("release")) { origins.remove(id); return; }
        if (method.equals("finalize")) {
            var origin = origins.remove(id);
            var pointer = (LongValue) self.getValue(self.referenceType().fieldByName("mNativeObject"));
            if (pointer.value() != 0 && origin != null) {
                ++matched;
                if (matched <= 8) System.out.println("surface trace: finalized while still open; allocation " + origin);
            }
            return;
        }
        var frames = thread.frames(0, Math.min(18,thread.frameCount()));
        if (frames.stream().noneMatch(f -> f.location().declaringType().equals(event.location().declaringType())
                && f.location().method().name().equals("readFromParcel"))) return;
        if (origins.size() >= 8192) throw new IllegalStateException("surface trace capacity exceeded");
        var symbols = frames.stream().map(f -> f.location().declaringType().name() + "." + f.location().method().name())
                .toList();
        origins.put(id,String.join(" <- ",symbols));
        ++captured;
    }
}
