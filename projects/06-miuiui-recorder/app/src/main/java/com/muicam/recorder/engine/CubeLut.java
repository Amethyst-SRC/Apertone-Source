package com.miuicam.recorder.engine;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.util.StringTokenizer;
import java.util.regex.Pattern;

/** Display-referred SDR RGB, normalized to the existing RGBA8 pipeline, R fastest. */
public final class CubeLut {
    public static final int LIMIT = 12 * 1024 * 1024;
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    public final int size;
    public final String version;
    private final byte[] rgba;
    private final ByteBuffer atlas;

    private CubeLut(int n, byte[] data) {
        size = n;
        rgba = data;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder();
            for (byte v : digest) hex.append(Integer.toHexString(256 + (v & 255)).substring(1));
            version = hex.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        atlas = ByteBuffer.allocateDirect(data.length);
        for (int b=0;b<n;b++) for (int r=0;r<n;r++) for (int g=0;g<n;g++)
            atlas.put(data, ((b*n+g)*n+r)*4, 4);
        atlas.rewind();
    }

    public ByteBuffer atlas() { return atlas.asReadOnlyBuffer(); }
    public boolean fits(int maxWidth) { return size * size <= maxWidth; }

    // Linear interpolation commutes with mixing at the vertices. Round once to RGBA8.
    static byte[] mix(byte[] rgba, int n, int percent) {
        if (percent == 100) return rgba;
        byte[] out = rgba.clone();
        for (int i=0;i<out.length;i+=4) {
            int p = i/4;
            for (int c=0;c<3;c++,p/=n) {
                double original = (p%n)*255.0/(n-1);
                out[i+c] = (byte)Math.round((original*(100-percent) + (rgba[i+c]&255)*percent)/100);
            }
        }
        return out;
    }
    byte[] photo(int percent) { return mix(rgba, size, percent); }
    void write(OutputStream out) throws IOException { out.write(rgba); }
    static boolean supported(int n) { return n==16 || n==17 || n==32 || n==33 || n==64 || n==65; }
    static CubeLut read(File file,int n,String digest) throws IOException {
        if (!supported(n) || file.length()!=4*n*n*n) throw new IOException("表数据长度错误");
        byte[] data = new byte[n*n*n*4];
        try (DataInputStream in=new DataInputStream(new FileInputStream(file))) { in.readFully(data); }
        CubeLut lut = new CubeLut(n,data);
        if (!lut.version.equals(digest)) throw new IOException("LUT 内容校验失败，请重新导入");
        return lut;
    }

    private static double number(String s) throws IOException {
        if (s.length()>64 || !NUMBER.matcher(s).matches()) throw new IOException("需要有限的十进制 RGB 数值");
        double value=Double.parseDouble(s);
        if (!(value>=0 && value<=1)) throw new IOException("RGB 或 DOMAIN 超出 0–1 范围");
        return value;
    }

    public static CubeLut parse(InputStream input) throws IOException {
        if (input==null) throw new IOException("无法打开所选文件");
        // Enforce size even when the provider omits or misreports OpenableColumns.SIZE.
        InputStream limited=new FilterInputStream(input) {
            int remaining=LIMIT;
            @Override public int read(byte[] b,int off,int len) throws IOException {
                int n=super.read(b,off,Math.min(len,remaining+1));
                if(n>0 && (remaining-=n)<0)throw new IOException("文件超过 12 MiB");
                return n;
            }
        };
        // Legacy exporters sometimes write a local-codepage TITLE. The display name
        // comes from the document. Never transcode or repair a numeric token.
        Reader reader = new InputStreamReader(limited, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE));
        Parser parser=new Parser();
        char[] buf=new char[16384];
        StringBuilder line=new StringBuilder();
        boolean first=true,comment=false,quoted=false;
        try {
            for(int len;(len=reader.read(buf))!=-1;) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                for(int i=0;i<len;i++) {
                    char ch=buf[i];
                    if(first){first=false;if(ch=='\ufeff')continue;}
                    if(ch=='\r'||ch=='\n'){
                        parser.line(line.toString());line.setLength(0);comment=quoted=false;
                    } else if(!comment) {
                        if(ch=='#'&&!quoted){comment=true;continue;}
                        if(ch=='"')quoted=!quoted;
                        if(line.length()>=8192)throw new IOException("单行内容过长");
                        line.append(ch);
                    }
                }
            }
        } catch(CharacterCodingException malformed){throw new IOException("请选择 UTF-8 编码的 .cube 文件");}
        parser.line(line.toString());
        return parser.finish();
    }

    private static final class Parser {
        int n,offset;
        boolean title,min,max;
        byte[] data;
        void line(String line) throws IOException {
            StringTokenizer fields=new StringTokenizer(line);
            if(!fields.hasMoreTokens())return;
            String key=fields.nextToken();
            if(!key.equals("TITLE") && line.indexOf('\ufffd')>=0)
                throw new IOException("数据区需要 UTF-8 编码");
            switch(key) {
                case "TITLE":
                    if(title || offset!=0 || !fields.hasMoreTokens())throw new IOException("TITLE 无效或重复");
                    title=true;return;
                case "LUT_1D_SIZE": throw new IOException("不支持 1D 或混合表");
                case "LUT_3D_SIZE":
                    if(n!=0 || fields.countTokens()!=1)throw new IOException("LUT_3D_SIZE 必须唯一");
                    try{ n=Integer.parseInt(fields.nextToken()); }
                    catch(NumberFormatException e){throw new IOException("网格尺寸无效");}
                    if(!supported(n))throw new IOException("只支持 16³、17³、32³、33³、64³、65³");
                    data=new byte[4*n*n*n];return;
                case "DOMAIN_MIN":
                case "DOMAIN_MAX":
                    boolean lower=key.equals("DOMAIN_MIN");
                    if(offset!=0 || (lower?min:max) || fields.countTokens()!=3)
                        throw new IOException("DOMAIN 无效或重复");
                    if(lower)min=true;else max=true;
                    while(fields.hasMoreTokens()) if(number(fields.nextToken())!=(lower?0:1))
                        throw new IOException("仅支持单位 DOMAIN 0–1");
                    return;
                default:
                    if(n==0)throw new IOException("缺少 LUT_3D_SIZE 或格式不支持");
                    if(fields.countTokens()!=2)throw new IOException("每行必须恰好包含 RGB 三个数值");
                    if(offset>=data.length)throw new IOException("数据超过 "+n+"³ 组");
                    data[offset++]=(byte)Math.round(255*number(key));
                    data[offset++]=(byte)Math.round(255*number(fields.nextToken()));
                    data[offset++]=(byte)Math.round(255*number(fields.nextToken()));
                    data[offset++]=(byte)255;
            }
        }
        CubeLut finish() throws IOException {
            if(n==0)throw new IOException("缺少 LUT_3D_SIZE");
            if(min!=max)throw new IOException("DOMAIN_MIN 和 DOMAIN_MAX 必须成对出现");
            if(offset!=data.length)throw new IOException("数据不足，需要 "+n+"³ 组");
            return new CubeLut(n,data);
        }
    }
}
