package es.cauce.finanzas;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;

/** Variante de SHA-256 y base64url utilizada por las preferencias de la hoja. */
final class PreferenceKeys {
    static String batch(String rows){
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            Base64.Encoder encoder=Base64.getUrlEncoder().withoutPadding();
            StringBuilder result=new StringBuilder();
            for(String line:rows.split("\n")){
                if(result.length()>0)result.append('\n');
                result.append(encoder.encodeToString(digest.digest(line.getBytes(StandardCharsets.UTF_8))));
            }
            return result.toString();
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
