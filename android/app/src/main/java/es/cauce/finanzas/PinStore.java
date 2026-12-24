package es.cauce.finanzas;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;

/** Verificador del PIN ligado a una clave que no se exporta del dispositivo. */
final class PinStore {
    private static final String ALIAS="cauce.pin.v1";
    private final SharedPreferences prefs;
    PinStore(Context c){prefs=c.getSharedPreferences("access_v1",Context.MODE_PRIVATE);}
    boolean ready(){return prefs.contains("check");}
    long waitSeconds(){
        long left=prefs.getLong("until",0)-System.currentTimeMillis();
        return Math.max(0,(left+999)/1000);
    }
    private byte[] mac(byte[] salt,byte[] digits,boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        Key k=ks.getKey(ALIAS,null);
        if(k==null&&create){
            KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256).setKeySize(256).setUnlockedDeviceRequired(true).build());
            k=gen.generateKey();
        }
        if(k==null)throw new GeneralSecurityException();
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(k);mac.update(salt);return mac.doFinal(digits);
    }
    void enroll(byte[] digits)throws Exception{
        if(digits.length!=4)throw new IllegalArgumentException();
        byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
        byte[] record=Arrays.copyOf(salt,48);
        System.arraycopy(mac(salt,digits,true),0,record,16,32);
        if(!prefs.edit().clear().putString("check",Base64.encodeToString(record,Base64.NO_WRAP)).commit())throw new GeneralSecurityException();
    }
    boolean verify(byte[] digits)throws Exception{
        if(!ready()||digits.length!=4||waitSeconds()>0)return false;
        byte[] rec=Base64.decode(prefs.getString("check",""),Base64.NO_WRAP);
        if(rec.length!=48)throw new GeneralSecurityException();
        if(MessageDigest.isEqual(Arrays.copyOfRange(rec,16,48),mac(Arrays.copyOf(rec,16),digits,false))){
            resetAttempts();return true;
        }
        int n=Math.min(10,prefs.getInt("tries",0)+1);
        long delay=n<5?0:Math.min(900000L,30000L<<(n-5));
        if(!prefs.edit().putInt("tries",n).putLong("until",System.currentTimeMillis()+delay).commit())throw new GeneralSecurityException();
        return false;
    }
    void resetAttempts(){prefs.edit().remove("until").remove("tries").apply();}
}
