package es.cauce.finanzas;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Subconjunto OOXML para extractos. No se evalúan fórmulas ni se abren recursos externos. */
public final class Workbook {
    public static final int LIMIT=12*1024*1024;
    public static byte[] read(InputStream raw,int limit) throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];int n;
        while((n=raw.read(buf))!=-1) {
            if(data.size()+n>limit)throw new IOException("El archivo excede el límite.");
            data.write(buf,0,n);
        } return data.toByteArray();
    }
    static void parse(byte[] bytes,DefaultHandler handler)throws Exception{
        String input=new String(bytes,StandardCharsets.UTF_8);
        if(input.indexOf('\0')>=0||input.contains("<!DOCTYPE")||input.contains("<!ENTITY")||input.contains("\ufffd"))throw new IOException("XML incompatible");
        SAXParserFactory sf=SAXParserFactory.newInstance();sf.setNamespaceAware(true);
        XMLReader reader=sf.newSAXParser().getXMLReader();
        reader.setEntityResolver((pub,sys)->{throw new SAXException("Referencia externa");});
        reader.setContentHandler(handler); reader.parse(new InputSource(new StringReader(input)));
    }
    public static List<List<String>> rows(byte[] data)throws Exception {
        byte[] strs=null,content=null;
        int left=32*1024*1024,parts=0;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(data))){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++parts>600)throw new IOException("Demasiadas partes");
                String key=entry.getName();
                byte[] part=read(zip,left);left-=part.length;
                if(key.equals("xl/sharedStrings.xml"))strs=part;
                if(key.equals("xl/workbook.xml")&&new String(part,StandardCharsets.UTF_8).matches("(?s).*date1904\\s*=\\s*['\"](?:1|true)['\"].*"))throw new IOException("Calendario no admitido");
                if(key.matches("xl/worksheets/sheet[0-9]+\\.xml")){
                    if(content!=null)throw new IOException("Usa una sola hoja por extracto");
                    content=part;
                }
            }
        }
        if(content==null)throw new IOException("No hay hoja");
        List<String> table=new ArrayList<>();
        if(strs!=null)parse(strs,new DefaultHandler(){
            final StringBuilder sb=new StringBuilder();boolean text;
            public void startElement(String u,String e,String q,Attributes a){if(e.equals("si"))sb.setLength(0);if(e.equals("t"))text=true;}
            public void characters(char[] ch,int st,int n){if(text)sb.append(ch,st,n);}
            public void endElement(String u,String e,String q)throws SAXException{
                if(e.equals("t"))text=false;
                if(e.equals("si")){if(table.size()>=200000)throw new SAXException("Demasiados textos");table.add(sb.toString());}
            }
        });
        List<List<String>> rows=new ArrayList<>();
        parse(content,new DefaultHandler(){
            List<String> row;final StringBuilder sb=new StringBuilder();
            int col,cells,total;String type;boolean capture;
            public void startElement(String u,String e,String q,Attributes a)throws SAXException{
                if(e.equals("row")){row=new ArrayList<>();col=0;if(rows.size()>=20000)throw new SAXException("Demasiadas filas");}
                if(row==null)return;
                if(e.equals("f"))throw new SAXException("No se aceptan fórmulas");
                if(e.equals("c")){
                    if(++cells>350000)throw new SAXException("Demasiadas celdas");
                    type=a.getValue("t");String ref=a.getValue("r");sb.setLength(0);
                    if(ref!=null){
                        col=0;
                        for(int i=0;i<ref.length()&&ref.charAt(i)>='A'&&ref.charAt(i)<='Z';i++){
                            col=26*col+ref.charAt(i)-64;
                            if(col>256)throw new SAXException("Demasiadas columnas");
                        } --col;
                    }
                }
                if(e.equals("v")||e.equals("t"))capture=true;
            }
            public void characters(char[] ch,int st,int n){if(capture)sb.append(ch,st,n);}
            public void endElement(String u,String e,String q)throws SAXException{
                if(row==null)return;
                if(e.equals("v")||e.equals("t"))capture=false;
                if(e.equals("c")){
                    String v=sb.toString().trim();
                    if("s".equals(type))v=table.get(Integer.parseInt(v)).trim();
                    if("e".equals(type)||col<0||col>=256||v.length()>5000||(total+=v.length())>4000000)throw new SAXException("Valor no admitido");
                    while(row.size()<=col)row.add("");row.set(col++,v);
                }
                if(e.equals("row")){if(!row.isEmpty())rows.add(row);row=null;}
            }
        }); return rows;
    }
    static void part(ZipOutputStream zip,String path,String body)throws IOException{
        zip.putNextEntry(new ZipEntry(path));zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"+body).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    static String xml(String s){return s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]","").replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}
    public static byte[] export(List<List<String>> rows)throws IOException{
        String rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships",
               ns="http://schemas.openxmlformats.org/spreadsheetml/2006/main",
               head="<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\""+rel+"/";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(bytes)){
            part(zip,"[Content_Types].xml","<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");
            part(zip,"_rels/.rels",head+"officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            part(zip,"xl/_rels/workbook.xml.rels",head+"worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
            part(zip,"xl/workbook.xml","<workbook xmlns=\""+ns+"\" xmlns:r=\""+rel+"\"><sheets><sheet name=\"Movimientos\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            StringBuilder sh=new StringBuilder("<worksheet xmlns=\""+ns+"\"><cols><col min=\"1\" max=\"10\" width=\"23\" customWidth=\"1\"/></cols><sheetData>");
            int ri=0;
            for(List<String> row:rows){
                ri++;sh.append("<row r=\"").append(ri).append("\">");int i=0;
                for(String v:row){
                    sh.append("<c r=\"").append((char)('A'+i)).append(ri);
                    if(i==2&&ri>1&&v.matches("-?\\d+(\\.\\d+)?"))sh.append("\"><v>").append(v).append("</v></c>");
                    else sh.append("\" t=\"inlineStr\"><is><t>").append(xml(v)).append("</t></is></c>");
                    i++;
                }sh.append("</row>");
            }
            part(zip,"xl/worksheets/sheet1.xml",sh.append("</sheetData><autoFilter ref=\"A1:J").append(ri).append("\"/></worksheet>").toString());
        } return bytes.toByteArray();
    }
}
