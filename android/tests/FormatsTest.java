package es.cauce.finanzas;
import java.nio.file.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public class FormatsTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static List<List<String>> read(String path)throws Exception{
        byte[] b=Files.readAllBytes(Paths.get(path));
        return StatementFiles.rows(StatementFiles.format(path,b),b);
    }
    static void bad(String format,byte[] b)throws Exception{
        try{StatementFiles.rows(format,b);throw new AssertionError("El archivo debió rechazarse");}
        catch(StatementFiles.Invalid expected){}
    }
    public static void main(String[] args)throws Exception{
        String path=args[0]+"/Ejemplo_";
        List<List<String>> bank=read(path+"cuenta.csv"),card=read(path+"prepago.pdf");
        check(bank.size()==7&&bank.get(1).get(1).equals("Nómina")&&bank.get(2).get(2).equals("-45,50"));
        check(card.size()==3&&card.get(1).get(2).equals("+90,00")&&card.get(2).get(2).equals("-10,00"));
        for(String sep:new String[]{";",",","\t","|"}){
            String sample="Fecha@Concepto@Importe\r\n01/02/2026@\"Pago, café \"\"Sol\"\"\nen tienda\"@\"-85,24\"".replace("@",sep);
            for(String enc:new String[]{"windows-1252","UTF-8","UTF-16"}){
                List<List<String>> data=StatementFiles.rows("CSV",sample.getBytes(enc));
                check(data.size()==2&&data.get(1).get(1).equals("Pago, café \"Sol\"\nen tienda")&&data.get(1).get(2).equals("-85,24"));
            }
        }
        check(StatementFiles.rows("TXT","sep=;\nFecha;Concepto;Importe\n12/12/2026;Prueba;0,35".getBytes(StandardCharsets.UTF_8)).size()==2);
        bad("CSV","Fecha,Concepto,Importe\n02/03/2026,\"Sin cerrar,-26".getBytes(StandardCharsets.UTF_8));
        bad("PDF","%PDF-incorrecto".getBytes(StandardCharsets.UTF_8));
        for(int i=1;i<args.length;i++)bad("PDF",Files.readAllBytes(Paths.get(args[i])));
        System.out.println("OK · CSV, TSV, TXT, PDF, codificaciones, comillas y rechazo de archivos inválidos.");
    }
}
