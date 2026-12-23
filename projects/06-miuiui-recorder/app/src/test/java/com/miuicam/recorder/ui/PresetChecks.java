package com.miuicam.recorder.ui;

import java.io.*;
import java.util.concurrent.*;

public final class PresetChecks {
    public static void main(String[] args) throws Exception {
        PresetDocument doc=new PresetDocument();
        int token=doc.begin();
        assert doc.read(new ByteArrayInputStream(new byte[262144]),token).length()==262144;
        try {
            doc.read(new ByteArrayInputStream(new byte[262145]),token);
            throw new AssertionError("oversize");
        } catch(IOException expected){assert expected.getMessage().contains("size");}
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        FutureTask<String> read=new FutureTask<>(()->doc.read(new InputStream(){
            public int read(){throw new AssertionError();}
            public int read(byte[] b) throws IOException {
                entered.countDown();
                try {release.await(3,TimeUnit.SECONDS);}
                catch(InterruptedException ex){throw new IOException(ex);}
                return -1;
            }
        },token));
        new Thread(read).start();
        assert entered.await(2,TimeUnit.SECONDS);
        doc.cancel();int next=doc.begin();
        assert !doc.current(token)&&doc.current(next)&&!read.isDone();
        release.countDown();
        try {read.get(2,TimeUnit.SECONDS);throw new AssertionError("applied late");}
        catch(ExecutionException ex){assert ex.getCause() instanceof InterruptedIOException;}
        assert doc.read(new ByteArrayInputStream("{}".getBytes("UTF-8")),next).equals("{}");
        System.out.println("PASS 256 KiB limit, blocked provider, cancelled page, stale result and retry");
    }
}
