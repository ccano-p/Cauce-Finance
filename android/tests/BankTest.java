package es.cauce.finanzas;
import java.lang.reflect.Method;
import java.util.*;
public class BankTest {
    private static void test(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Method m=StatementFiles.class.getDeclaredMethod("bankRow",String.class,boolean.class,int.class);
        m.setAccessible(true);
        String sep=" \ue000 ";
        String account=sep+String.join(sep,"05/01/2027","06/01/2027","Pago","Tienda","-5.3","EUR","842.99","EUR");
        String card=sep+String.join(sep,"06/01/2027","Tienda  dos","-15","EUR");
        test(m.invoke(null,account,true,1).equals(Arrays.asList("06/01/2027","Pago","Tienda","-5.3","EUR","")));
        test(m.invoke(null,card,false,1).equals(Arrays.asList("06/01/2027","Tienda dos","","-15","EUR","")));
        for(String bad:new String[]{account.replace("EUR","USD"),account.replace("-5.3","-"),account.replace("842.99","")}) {
            try{m.invoke(null,bad,true,1);throw new AssertionError("Fila inválida");}
            catch(java.lang.reflect.InvocationTargetException e){test(e.getCause() instanceof StatementFiles.Invalid);}
        }
        String k=PreferenceKeys.batch("uno\ndos");
        test(k.equals(PreferenceKeys.batch("uno")+"\n"+PreferenceKeys.batch("dos")));
        System.out.println("OK · PDF de cuenta y tarjeta, fecha de operación, saldo, divisa y claves.");
    }
}
