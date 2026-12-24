package es.cauce.finanzas;
import java.io.*;
import java.util.*;
import java.nio.charset.*;
import java.util.regex.*;
import java.text.Normalizer;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

/** El contenido se transforma en filas. La asignación de cuenta y la confirmación siguen en la interfaz. */
final class StatementFiles {
    static final class Invalid extends IOException { Invalid(String reason){super(reason);} }
    static String format(String name,byte[] b)throws Invalid{
        String sig=new String(b,0,Math.min(5,b.length),StandardCharsets.US_ASCII);
        String ext=name.substring(name.lastIndexOf('.')+1).toUpperCase(Locale.ROOT);
        if(sig.equals("%PDF-"))return "PDF";
        if(sig.startsWith("PK")&&("XLSX".equals(ext)||!name.contains(".")))return "XLSX";
        if(Arrays.asList("CSV","TSV","TXT").contains(ext))return ext;
        throw new Invalid("Usa un archivo XLSX, CSV, TSV, TXT delimitado o PDF con texto seleccionable.");
    }
    static List<List<String>> rows(String type,byte[] data)throws Exception {
        if(type.equals("XLSX"))return Workbook.rows(data);
        if(type.equals("PDF"))return pdf(data);
        if(data.length>5500000)throw new Invalid("Divide el extracto de texto en archivos más pequeños.");
        String text;
        if(data.length>=2&&((data[0]==-1&&data[1]==-2)||(data[0]==-2&&data[1]==-1)))
            text=new String(data,StandardCharsets.UTF_16);
        else {
            text=new String(data,StandardCharsets.UTF_8);
            if(text.contains("\ufffd"))text=new String(data,Charset.forName("windows-1252"));
        }
        if(text.contains("\0")||text.contains("\ufffd"))throw new Invalid("Guarda el extracto como CSV UTF-8.");
        text=text.replaceFirst("^\ufeff","").replace("\r\n","\n").replace('\r','\n');
        Matcher m=Pattern.compile("(?i)^sep=([,;|\t]) *\n").matcher(text);
        if(m.find())return split(text.substring(m.end()),m.group(1).charAt(0));
        // Reconocer las columnas fuera de comillas, incluso con cabeceras informativas previas.
        int max=0;char best=0;
        for(char sep:new char[]{';','\t','|',','}){
            int score=0, lines=0,p=0;
            while(p<text.length()&&p<65536&&lines++<50){
                int end=text.indexOf('\n',p);if(end<0)end=text.length();
                String line=text.substring(p,end);p=end+1;
                int cols=0;boolean quoted=false;
                for(int k=0;k<line.length();k++){
                    char c=line.charAt(k);
                    if(c=='"')quoted=!quoted;
                    else if(!quoted&&c==sep)cols++;
                }
                if(cols>=2)score+=1+(line.toLowerCase(Locale.ROOT).matches(".*(fecha|date|concepto|importe|amount).*")?100:0);
            }
            if(score>max){best=sep;max=score;}
        }
        if(best==0)throw new Invalid("No encuentro tres columnas. Separa los campos con punto y coma, coma, tabulador o barra vertical.");
        return split(text,best);
    }
    private static List<List<String>> split(String s,char sep)throws Invalid{
        List<List<String>> rows=new ArrayList<>();
        List<String> row=new ArrayList<>();StringBuilder cell=new StringBuilder();
        boolean quoted=false,after=false;int cells=0;
        for(int i=0;i<=s.length();i++){
            char c=i==s.length()?'\n':s.charAt(i);
            if(quoted){
                if(c!='"')cell.append(c);
                else if(i+1<s.length()&&s.charAt(i+1)=='"'){cell.append('"');i++;}
                else {quoted=false;after=true;}
            }else if(c==sep||c=='\n'){
                if(row.size()>=150||++cells>350000)throw new Invalid("Demasiadas columnas o celdas. Divide el archivo.");
                row.add(cell.toString().trim());cell.setLength(0);after=false;
                if(c=='\n'){
                    if(row.size()>1||!row.get(0).isEmpty())rows.add(row);
                    if(rows.size()>20000)throw new Invalid("Divide el archivo en grupos de hasta 20.000 filas.");
                    row=new ArrayList<>();
                }
            }else if(c=='"'&&cell.length()==0&&!after)quoted=true;
            else if(after){if(c!=' '&&c!='\t')throw new Invalid("Hay texto fuera de las comillas del CSV.");}
            else cell.append(c);
            if(cell.length()>16384)throw new Invalid("Campo de texto demasiado largo.");
        }
        if(quoted||rows.size()<2)throw new Invalid("Revisa las comillas, los encabezados y las filas de datos.");
        return rows;
    }
    private static final String DATE="(?:\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{4}|\\d{4}-\\d{2}-\\d{2})";
    private static final String MONEY="(?:[+-] ?)?(?:\\d{1,3}(?:\\.\\d{3})+,\\d{2}|\\d{1,3}(?:,\\d{3})+\\.\\d{2}|\\d+[.,]\\d{2})(?: ?(?:€|EUR))?";
    private static final Pattern START=Pattern.compile("^("+DATE+") +(?:(?:"+DATE+") +)?(.+)$");
    private static final Pattern DATED=Pattern.compile("^\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{2,4}.*");
    private static final Pattern AMOUNT=Pattern.compile(" (?:"+MONEY+")$",Pattern.CASE_INSENSITIVE);
    private static final String HELP="Usa un PDF con fecha, concepto e importe en una línea por movimiento, o elige CSV o XLSX.";
    /** En estas dos exportaciones cada celda de la hoja es un bloque PDF.
     * Conservamos sus límites incluso si un comercio contiene espacios repetidos. */
    private static final char CELL='\ue000';
    private static final class TableReader extends PDFTextStripper {
        TableReader()throws IOException{super();}
        @Override protected void writeString(String text,List<com.tom_roush.pdfbox.text.TextPosition> positions)throws IOException{
            super.writeString(CELL+text.replace(CELL,' '),positions);
        }
    }
    private static final String ACCOUNT_HEADER="FECHA VALOR FECHA CONCEPTO MOVIMIENTO IMPORTE DIVISA DISPONIBLE DIVISA OBSERVACIONES";
    private static final String CARD_HEADER="FECHA CONCEPTO MOVIMIENTO IMPORTE DIVISA";
    private static final Pattern BANK_AMOUNT=Pattern.compile("[+-]?\\d{1,10}(?:[.,]\\d{1,2})?");
    private static List<String> bankRow(String raw,boolean account,int page)throws Invalid{
        Invalid fail=new Invalid("No se distinguen todas las columnas en la página "+page+". Usa el CSV o XLSX del banco.");
        List<String> cells=new ArrayList<>();
        for(String v:raw.split(String.valueOf(CELL))){
            String value=v.replace('−','-').replaceAll("[\\s\\p{Z}]+"," ").trim();
            if(!value.isEmpty())cells.add(value);
        }
        int start=account?2:1;
        if(cells.size()<start+(account?5:3))throw fail;
        for(int k=0;k<start;k++)if(!cells.get(k).matches(DATE))throw fail;
        // La última columna Observaciones puede estar vacía. El saldo no es un movimiento.
        int last=cells.size()-1;
        String note="";
        if(account&&!"EUR".equalsIgnoreCase(cells.get(last)))note=cells.get(last--);
        if(account){
            if(!"EUR".equalsIgnoreCase(cells.get(last--))||!BANK_AMOUNT.matcher(cells.get(last--)).matches())throw fail;
        }
        if(!"EUR".equalsIgnoreCase(cells.get(last--)))throw fail;
        String amount=cells.get(last--);
        if(!BANK_AMOUNT.matcher(amount).matches()||(last!=start&&last!=start+1))throw fail;
        String concept=cells.get(start),movement=last==start?"":cells.get(last);
        if(concept.endsWith("-")||movement.endsWith("-"))throw fail;
        return Arrays.asList(cells.get(start-1),concept,movement,amount,"EUR",note);
    }

    private static List<List<String>> pdf(byte[] data)throws Invalid{
        List<List<String>> out=new ArrayList<>();
        out.add(Arrays.asList("Fecha","Concepto","Importe","Divisa"));
        try(PDDocument doc=PDDocument.load(data)){
            if(doc.isEncrypted()||doc.getNumberOfPages()>80)throw new Invalid("Usa un PDF sin contraseña de hasta 80 páginas.");
            PDFTextStripper reader=new TableReader();
            reader.setSortByPosition(true);reader.setLineSeparator("\n");reader.setPageEnd("\f");
            String[] pages=reader.getText(doc).split("\f",-1);
            int layout=0,chars=0;
            for(int i=0;i<doc.getNumberOfPages();i++){
                if(i>=pages.length||pages[i].trim().isEmpty())throw new Invalid("No hay texto seleccionable en la página "+(i+1)+". Elige CSV o XLSX.");
                if((chars+=pages[i].length())>2500000)throw new Invalid("Divide el PDF en varios extractos.");
                int before=out.size();
                for(String raw:pages[i].split("\n")){
                    String line=raw.replace(String.valueOf(CELL),"").replace('−','-').replaceAll("[\\s\\p{Z}]+"," ").trim();
                    if(line.length()>1024)throw new Invalid(HELP);
                    String upper=Normalizer.normalize(line.toUpperCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}","");
                    if(upper.equals(ACCOUNT_HEADER)||upper.equals(CARD_HEADER)){
                        int kind=upper.equals(ACCOUNT_HEADER)?3:4;
                        if(layout!=0&&layout!=kind)throw new Invalid(HELP);
                        layout=kind;
                        out.set(0,Arrays.asList("Fecha","Concepto","Movimiento","Importe","Divisa","Observaciones"));
                        continue;
                    }
                    if(layout>=3){
                        if(line.isEmpty()||upper.equals("MOVIMIENTOS")||upper.startsWith("FECHA DE GENERACION DEL INFORME"))continue;
                        if(!DATED.matcher(line).matches())throw new Invalid("Fila de formato inesperado en la página "+(i+1)+". Elige CSV o XLSX.");
                        out.add(bankRow(raw,layout==3,i+1));
                        if(out.size()>20000)throw new Invalid("Divide el PDF en varios extractos.");
                        continue;
                    }
                    if(upper.matches(".*\\b(?:MONEDA|DIVISA|CURRENCY|IMPORTE|AMOUNT)\\s*[:(]?\\s*(USD|GBP|CHF|JPY|CAD|AUD)\\b.*"))throw new Invalid("Solo se admiten extractos en euros.");
                    if(upper.matches(".*\\b(IMPORTE|AMOUNT)\\b.*")&&upper.matches(".*\\b(CONCEPTO|DESCRIPCION|MOVIMIENTO|DESCRIPTION|DETALLE|COMERCIO)\\b.*")){
                        if(upper.matches(".*\\b(DEBE|HABER|CARGO|ABONO|DEBIT|CREDIT|USD|GBP|CHF|DIVISA EXTRANJERA)\\b.*"))throw new Invalid(HELP);
                        int bal=Math.max(upper.indexOf("SALDO"),upper.indexOf("BALANCE"));
                        if(bal>=0&&bal<Math.max(upper.indexOf("IMPORTE"),upper.indexOf("AMOUNT")))throw new Invalid(HELP);
                        layout=bal<0?1:2;continue;
                    }
                    if(!DATED.matcher(line).matches()){
                        if(layout>0&&AMOUNT.matcher(line).find()&&!upper.matches("^(TOTAL|SALDO|BALANCE|RESUMEN|SUBTOTAL).*"))throw new Invalid(HELP);
                        continue;
                    }
                    Matcher start=START.matcher(line);
                    if(layout==0||!start.matches())throw new Invalid("Formato no reconocido en la página "+(i+1)+". "+HELP);
                    String rest=start.group(2),amount="";
                    for(int j=0;j<layout;j++){
                        Matcher tail=AMOUNT.matcher(rest);
                        if(!tail.find())throw new Invalid("No se distingue el importe del saldo en la página "+(i+1)+". "+HELP);
                        amount=tail.group().trim();rest=rest.substring(0,tail.start()).trim();
                    }
                    if(rest.matches(".*(?:^| )[+-]?\\d{1,3}$")||rest.isEmpty()||AMOUNT.matcher(rest).find()||rest.matches(".*[+\\-($£]$")||rest.matches("(?i).*\\b(USD|GBP|CHF|JPY|CAD|AUD)$"))throw new Invalid(HELP);
                    rest=rest.replaceFirst(" +"+DATE+"$","");
                    out.add(Arrays.asList(start.group(1).replace('.','/'),rest,amount,"EUR"));
                    if(out.size()>20000)throw new Invalid("Divide el PDF en varios extractos.");
                }
                if(before==out.size())throw new Invalid("No se detectan movimientos en la página "+(i+1)+". "+HELP);
            }
            if(out.size()<2)throw new Invalid(HELP);
            return out;
        }catch(Invalid ex){throw ex;}
        catch(Exception|LinkageError ex){throw new Invalid("No se pudo leer el PDF. Comprueba que se pueda copiar el texto y que no tenga contraseña. Prueba también con CSV o XLSX.");}
    }
}
