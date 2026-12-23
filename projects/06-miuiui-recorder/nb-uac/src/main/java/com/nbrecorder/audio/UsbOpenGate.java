package com.nbrecorder.audio;

import java.io.IOException;
import java.util.concurrent.*;

/**
 * One lease per Host path, from submission until session close. Timing out only
 * abandons the handoff. The original worker retains ownership until it returns.
 */
public final class UsbOpenGate {
    public interface Op<T> {
        T open() throws IOException;
        void dispose(T value);
        String invalid();
        long remainingMs();
    }
    private final ConcurrentMap<String,Lease<?>> owners=new ConcurrentHashMap<>();
    private final Executor executor;
    public UsbOpenGate(Executor executor){this.executor=executor;}
    public final class Lease<T> implements AutoCloseable {
        private final String path;
        private final Op<T> op;
        private T value;
        private IOException error;
        private boolean abandoned,done;
        private Runnable onRelease;
        private synchronized String state() {
            return abandoned ? "DRAINING" : done ? "OWNED" : "OPENING";
        }
        private Lease(String path,Op<T> op){this.path=path;this.op=op;}
        private String invalid(){
            String why=op.invalid();
            return why!=null?why:op.remainingMs()<=0?"OPEN_DEADLINE":null;
        }
        private void run(){
            T result=null;
            IOException failure=null;
            try{
                String why=invalid();
                if(why!=null)throw new IOException(why);
                result=op.open();
                if(result==null)throw new IOException("OPEN_FRAMEWORK_NULL");
            }catch(IOException e){failure=e;}
            catch(RuntimeException | LinkageError e){failure=new IOException("OPEN_FRAMEWORK_EXCEPTION",e);}
            synchronized(this){
                if(!abandoned){
                    value=result;error=failure;done=true;notifyAll();return;
                }
            }
            try{if(result!=null)op.dispose(result);}
            finally{close();}
        }
        public T await()throws IOException{
            try{
                synchronized(this){
                    while(true){
                        String why=invalid();
                        if(why!=null)throw new IOException(why);
                        if(done){
                            if(error!=null)throw error;
                            return value;
                        }
                        wait(Math.max(1,Math.min(25,op.remainingMs())));
                    }
                }
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();abandon();throw new IOException("CANCELLED",e);
            }catch(IOException|RuntimeException e){abandon();throw e;}
        }
        private void abandon(){
            synchronized(this){abandoned=true;if(!done)return;}
            try{if(value!=null)op.dispose(value);}
            finally{close();}
        }
        @Override public void close(){
            Runnable callback;
            synchronized(this) {
                if (!owners.remove(path, this)) return;
                callback = onRelease;
                onRelease = null;
            }
            if (callback != null) callback.run();
        }
    }

    public String state(String path) {
        Lease<?> owner = owners.get(path);
        return owner == null ? "FREE" : owner.state();
    }

    /** Only the latest preview request is eligible after disposal. */
    public void afterRelease(String path, Runnable callback) {
        Lease<?> owner = owners.get(path);
        if (owner != null) synchronized (owner) {
            if (owners.get(path) == owner) { owner.onRelease = callback; return; }
        }
        callback.run();
    }

    public <T> Lease<T> submit(String path,Op<T> op)throws IOException{
        Lease<T> lease=new Lease<>(path,op);
        if(owners.putIfAbsent(path,lease)!=null)throw new IOException("OPEN_IN_FLIGHT");
        try{executor.execute(lease::run);}
        catch(RejectedExecutionException busy){lease.close();throw new IOException("OPEN_CAPACITY",busy);}
        return lease;
    }
}
