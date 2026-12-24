package es.cauce.finanzas;
import java.io.*;
import java.util.Arrays;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;

final class Vault {
    static final int MAX=16*1024*1024;
    private static final byte[] MAGIC="CAUCE01".getBytes(StandardCharsets.US_ASCII);
    static byte[] seal(SecretKey key,byte[] plain)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key);
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(c.getIV());b.write(c.doFinal(plain));return b.toByteArray();
    }
    static byte[] open(SecretKey key,byte[] encrypted)throws Exception{
        if(encrypted.length<28)throw new IOException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,encrypted,0,12));
        return c.doFinal(encrypted,12,encrypted.length-12);
    }
    static SecretKey derive(String secret,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(secret.toCharArray(),salt,600000,256);
        try{return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),"AES");}
        finally{spec.clearPassword();}
    }
    static byte[] backup(String password,byte[] data)throws Exception{
        byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(MAGIC);b.write(salt);
        b.write(seal(derive(password,salt),data));return b.toByteArray();
    }
    static byte[] restore(String password,byte[] b)throws Exception{
        int off=MAGIC.length;
        if(b.length<off+44||!Arrays.equals(MAGIC,Arrays.copyOf(b,off)))throw new IOException();
        return open(derive(password,Arrays.copyOfRange(b,off,off+16)),Arrays.copyOfRange(b,off+16,b.length));
    }
}
