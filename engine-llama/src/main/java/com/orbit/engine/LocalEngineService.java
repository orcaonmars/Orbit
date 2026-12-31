package com.orbit.engine;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;

/** Bound in an isolated UID without app storage or permissions. A recreated service still shares one native runtime. */
public final class LocalEngineService extends Service {
    // JNI model/context are process-wide. Queue retirement and the next binding on the same worker.
    // Only this worker accesses loadedLibrary; cancellation is a separate atomic JNI flag.
    private static boolean loadedLibrary;
    private static final EngineLifetime lifetime = new EngineLifetime(
        Executors.newSingleThreadExecutor(),
        NativeEngine::cancel,
        () -> { if (loadedLibrary) NativeEngine.unload(); }
    );
    private EngineLifetime.Lease binding;
    @Override public IBinder onBind(Intent intent) {
        final EngineLifetime.Lease opened = lifetime.open();
        binding = opened;
        // Each binding has its own receiver. A queued message from a retired binding cannot use a new lease.
        return new Messenger(new Handler(Looper.getMainLooper(), m -> handle(opened,m))).getBinder();
    }
    @Override public boolean onUnbind(Intent intent) {
        retire();
        return false;
    }
    @Override public void onDestroy() { retire(); super.onDestroy(); }
    private void retire() {
        lifetime.retire(binding);
        binding=null;
    }
    private static Bundle value(String key, String value) {
        Bundle b=new Bundle(); b.putString(key,value); return b;
    }
    private static boolean reply(Messenger peer,int id,int kind,Bundle data) {
        Message m=Message.obtain(null,kind,id,0);m.setData(data);
        try { peer.send(m); return true; } catch(RemoteException ex){return false;}
    }
    private boolean handle(EngineLifetime.Lease lease, Message m) {
        if(m.sendingUid != getApplicationInfo().uid || m.replyTo == null) return true;
        if (EngineDeviceChecks.handle(this, m)) return true;
        int op=m.what;
        int id=m.arg1;
        Messenger peer=m.replyTo;
        if(op==EngineWire.CANCEL){
            lifetime.cancel(lease,id,peer);
            return true;
        }
        Bundle args=m.getData();
        final ParcelFileDescriptor input;
        try {
            if (op == EngineWire.LOAD) {
                Object value = args.getParcelable(EngineWire.MODEL_DESCRIPTOR);
                if (!(value instanceof ParcelFileDescriptor)) {
                    reply(peer,id,EngineWire.ERROR,value("code","invalid_model")); return true;
                }
                input = (ParcelFileDescriptor)value;
            } else input = null;
        } catch (BadParcelableException | ClassCastException error) {
            reply(peer,id,EngineWire.ERROR,value("code","invalid_model")); return true;
        }
        EngineLifetime.Submission submission=lifetime.submit(lease,id,peer,job->{
            Bundle result=new Bundle(); int kind=EngineWire.OK;
            boolean cancelled;
            try{
                if(!lifetime.begin(job,()->{ NativeEngine.resetCancel();loadedLibrary=true; }))
                    throw new IllegalStateException("cancelled");
                switch(op){
                    case EngineWire.LOAD:
                        NativeEngine.load(input.getFd(),args.getInt("context",4096));break;
                    case EngineWire.UNLOAD: NativeEngine.unload();break;
                    case EngineWire.GENERATE:
                        long generated=NativeEngine.generate(utf8(args.getString("prompt")),args.getInt("maxTokens",512),bytes->{
                            Bundle b=new Bundle();b.putByteArray("bytes",bytes);
                            if(!lifetime.canReply(job) || !reply(peer,id,EngineWire.CHUNK,b))
                                throw new IllegalStateException("disconnected");
                        });
                        if(generated>0) result.putLong(EngineWire.GENERATION_NANOS,generated);
                        break;
                    case EngineWire.BENCH: result=benchResult(NativeEngine.bench());break;
                    case EngineWire.METADATA:
                        result.putString("name",text(NativeEngine.metadata(false)));
                        result.putString("template",text(NativeEngine.metadata(true)));break;
                    case EngineWire.RENDER:
                        result.putString("text",text(NativeEngine.render(rows(args,"roles"),rows(args,"contents"),utf8(args.getString("template","")))));break;
                    case EngineWire.COUNT: result.putInt("tokens",NativeEngine.count(utf8(args.getString("prompt"))));break;
                    default: throw new IllegalArgumentException("invalid");
                }
            }catch(LinkageError ex){kind=EngineWire.ERROR;result=value("code","unavailable");}
             catch(RuntimeException ex){kind=EngineWire.ERROR;result=value("code",safeCode(ex.getMessage()));}
            finally { closeInput(input); cancelled=lifetime.finish(job); }
            if(cancelled){kind=EngineWire.ERROR;result=value("code","cancelled");}
            reply(peer,id,kind,result);
        });
        if(submission!=EngineLifetime.Submission.ACCEPTED) {
            closeInput(input);
            reply(peer,id,EngineWire.ERROR,value("code",submission==EngineLifetime.Submission.BUSY?"busy":"cancelled"));
        }
        return true;
    }
    static Bundle benchResult(long[] sample) {
        if (sample == null || sample.length != 2 || sample[0] <= 0 || sample[0] > Integer.MAX_VALUE ||
            sample[1] < 10_000_000_000L) throw new IllegalArgumentException("invalid");
        Bundle b = new Bundle();
        b.putInt("tokens", (int)sample[0]);
        b.putLong("elapsedMillis", sample[1] / 1_000_000L);
        b.putDouble("tokensPerSecond", sample[0] * 1_000_000_000.0 / sample[1]);
        return b;
    }
    private static String safeCode(String s) {
        if(s==null)return "engine_error";
        switch(s) {
            case "not_loaded":case "cancelled":case "load_failed":case "invalid_model":
            case "decode_failed":case "memory":case "unsupported_template":case "context_full":
            case "too_large":case "invalid_context":case "invalid_prompt":case "invalid":
                return s;
            default:return "engine_error";
        }
    }
    private static void closeInput(ParcelFileDescriptor input) {
        if (input != null) try { input.close(); } catch (IOException ignored) { /* Already released. */ }
    }
    private static String text(byte[] b){return new String(b,StandardCharsets.UTF_8);}
    private static byte[] utf8(String s){
        if(s==null)throw new IllegalArgumentException("invalid");
        if(s.length()>120*1024)throw new IllegalArgumentException("too_large");
        return s.getBytes(StandardCharsets.UTF_8);
    }
    private static byte[][] rows(Bundle b,String k){
        List<String> values=b.getStringArrayList(k);
        if(values==null || values.size()>1024)throw new IllegalArgumentException("invalid");
        byte[][] items=new byte[values.size()][];
        int size=0;
        for(int i=0;i<items.length;i++){
            items[i]=utf8(values.get(i));size+=items[i].length;
            if(size>120*1024)throw new IllegalArgumentException("too_large");
        }
        return items;
    }
}
