package com.orbit.engine;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bound in the private :engine process. Native objects are confined to a single executor. */
public final class LocalEngineService extends Service {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Object state = new Object();
    private Job active;
    private static final class Job {
        final int id; final Messenger peer;
        boolean cancelled, started;
        Job(Message m) { id=m.arg1; peer=m.replyTo; }
    }
    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), this::handle));
    @Override public IBinder onBind(Intent intent) { return inbox.getBinder(); }
    @Override public boolean onUnbind(Intent intent) {
        stopCurrent();
        worker.execute(() -> { if (loadedLibrary) NativeEngine.unload(); });
        return false;
    }
    @Override public void onDestroy() { stopCurrent(); worker.shutdown(); super.onDestroy(); }
    private boolean loadedLibrary;
    private void stopCurrent() {
        synchronized(state) { if (active!=null) cancel(active); }
    }
    private void cancel(Job job) {
        job.cancelled=true;
        if(job.started) NativeEngine.cancel();
    }
    private static Bundle value(String key, String value) {
        Bundle b=new Bundle(); b.putString(key,value); return b;
    }
    private static boolean reply(Job job,int kind,Bundle data) {
        Message m=Message.obtain(null,kind,job.id,0);m.setData(data);
        try { job.peer.send(m); return true; } catch(RemoteException ex){return false;}
    }
    private boolean handle(Message m) {
        if(m.sendingUid!=android.os.Process.myUid() || m.replyTo==null)return true;
        int op=m.what;
        Job job=new Job(m);
        synchronized(state){
            if(op==EngineWire.CANCEL){
                if(active!=null && active.id==job.id && active.peer.equals(job.peer))cancel(active);
                return true;
            }
            if(active!=null){reply(job,EngineWire.ERROR,value("code","busy"));return true;}
            active=job;
        }
        Bundle args=m.getData();
        worker.execute(()->{
            Bundle result=new Bundle(); int kind=EngineWire.OK;
            try{
                synchronized(state){
                    if(job.cancelled)throw new IllegalStateException("cancelled");
                    NativeEngine.resetCancel();loadedLibrary=true;job.started=true;
                }
                switch(op){
                    case EngineWire.LOAD:
                        NativeEngine.load(modelPath(args.getString("path")),args.getInt("context",4096));break;
                    case EngineWire.UNLOAD: NativeEngine.unload();break;
                    case EngineWire.GENERATE:
                        NativeEngine.generate(utf8(args.getString("prompt")),args.getInt("maxTokens",512),bytes->{
                            Bundle b=new Bundle();b.putByteArray("bytes",bytes);
                            if(!reply(job,EngineWire.CHUNK,b))throw new IllegalStateException("disconnected");
                        }); break;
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
             catch(IOException|RuntimeException ex){kind=EngineWire.ERROR;result=value("code",safeCode(ex.getMessage()));}
            synchronized(state){
                if(job.cancelled){kind=EngineWire.ERROR;result=value("code","cancelled");}
                active=null;
            }
            reply(job,kind,result);
        });return true;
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
    private byte[] modelPath(String path) throws IOException {
        if(path==null || !new File(path).isAbsolute())throw new IOException("invalid_model");
        File f=new File(path).getCanonicalFile();
        if(!f.toPath().startsWith(getFilesDir().getCanonicalFile().toPath()) ||
           !f.isFile() || f.length()<24 || !f.getName().toLowerCase(Locale.ROOT).endsWith(".gguf"))throw new IOException("invalid_model");
        try(DataInputStream in=new DataInputStream(new FileInputStream(f))) {
            if(in.readInt()!=0x47475546)throw new IOException("invalid_model");
        }
        return utf8(f.getAbsolutePath());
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
