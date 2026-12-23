package com.nbrecorder.audio;

import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;

final class UsbProduct {
    static boolean suspect(String s){
        return s==null || s.trim().isEmpty() || s.indexOf('?')>=0 || s.indexOf('\ufffd')>=0;
    }
    static int length(byte[] b,int n){
        if(n<4 || n>b.length || b[1]!=3)return 0;
        int end=b[0]&255;
        return end>=4 && end<=n && end%2==0 ? end : 0;
    }
    static String decode(byte[] b,int n){
        int end=length(b,n);
        if(end==0)return null;
        while(end>2 && b[end-1]==0 && b[end-2]==0)end-=2;
        try {
            String s=StandardCharsets.UTF_16LE.newDecoder().decode(ByteBuffer.wrap(b,2,end-2)).toString().trim();
            for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))return null;
            return suspect(s)?null:s;
        }catch(CharacterCodingException invalid){return null;}
    }
}
