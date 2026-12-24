package es.cauce.finanzas;
import java.nio.file.*;
import java.util.*;
import javax.crypto.AEADBadTagException;

public final class CoreTest {
    public static void main(String[] args)throws Exception{
        List<List<String>> bank=Arrays.asList(
            Arrays.asList("Fecha","Concepto","Importe","Divisa"),
            Arrays.asList("01/12/2026","Nómina","1600.00","EUR"),
            Arrays.asList("03/12/2026","Mercadona","-45.50","EUR"),
            Arrays.asList("05/12/2026","Recarga de tarjetas prepago","-90.00","EUR"),
            Arrays.asList("08/12/2026","Trade Republic","-300.00","EUR"),
            Arrays.asList("11/12/2026","Bizum enviado","-12.00","EUR"),
            Arrays.asList("15/12/2026","Trade Republic","50.00","EUR"));
        List<List<String>> card=Arrays.asList(
            Arrays.asList("Fecha","Concepto","Importe","Divisa"),
            Arrays.asList("07/12/2026","Carga de tarjeta prepago","90.00","EUR"),
            Arrays.asList("08/12/2026","Restaurante Kebab","-10.00","EUR"));
        for(List<List<String>> rows:Arrays.asList(bank,card)){
            byte[] file=Workbook.export(rows);
            if(!Workbook.rows(file).equals(rows))throw new AssertionError("XLSX");
            if(args.length>0)Files.write(Paths.get(args[0],rows==bank?"Ejemplo_cuenta.xlsx":"Ejemplo_prepago.xlsx"),file);
            String secret=UUID.randomUUID().toString();
            byte[] copy=Vault.backup(secret,file);
            if(!Arrays.equals(file,Vault.restore(secret,copy)))throw new AssertionError("Copia");
            try{Vault.restore(UUID.randomUUID().toString(),copy);throw new AssertionError("Contraseña errónea");}
            catch(AEADBadTagException expected){}
        }
        System.out.println("OK: lectura, exportación y restauración cifrada.");
    }
}
